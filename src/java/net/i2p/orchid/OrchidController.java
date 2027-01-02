package net.i2p.orchid;
/*
 *  Copyright 2014 zzz (zzz@mail.i2p)
 *
 *  BSD License
 */

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.subgraph.orchid.IsolationLimitException;
import com.subgraph.orchid.Tor;
import com.subgraph.orchid.TorClient;
import com.subgraph.orchid.TorConfig;
import com.subgraph.orchid.TorInitializationListener;
import com.subgraph.orchid.config.TorConfigImpl;
import com.subgraph.orchid.config.TorConfigProperties;

import net.i2p.I2PAppContext;
import net.i2p.app.*;
import static net.i2p.app.ClientAppState.*;
import net.i2p.util.Log;
import net.i2p.util.SimpleTimer2;

/**
 * This handles the starting and stopping of Orchid itself.
 *
 * This is instantiated and started by the servlet to avoid class loader issues later.
 * Starting from client.config caused class loader problems.
 *
 * We implement ClientApp so we may register with the ClientAppManager,
 * as this is how i2ptunnel finds us.
 *
 * @author zzz
 */
public class OrchidController implements ClientApp, TorInitializationListener, Outproxy {
    private final Log _log;
    private volatile ClientAppState _state;
    private final I2PAppContext _context;
    private final ClientAppManager _mgr;
    private final File _configDir;
    private final File _configFile;
    private TorClient _client;
    private OrchidLogHandler _logger;
    /** why Orchid was not started, for the console, or null */
    private volatile String _startProblem;
    /** tries again to register while another outproxy is registered; guarded by this */
    private RegisterRetry _retry;
    /** what loadConfig() skipped in orchid.config, for the console */
    private volatile List<String> _configProblems = Collections.emptyList();

    private static final String DEFAULT_CONFIG_DIR = ".orchid";
    private static final String REGISTERED_NAME = Outproxy.NAME;
    private static final String CONFIG_FILE = "orchid.config";
    /** shipped in the su3 in place of orchid.config, which an update would overwrite */
    private static final String DEFAULT_CONFIG_FILE = "orchid.config.default";
    /** Tor's geoip database, relative to the plugin directory */
    private static final String GEOIP_FILE = "geoip/geoip.gz";
    /** isolation keys of destination hosts, for IsolateDestAddr */
    private static final String DEST_KEY_PREFIX = "i2p-outproxy:";
    /** how often to try again to register as the outproxy */
    static long REGISTER_RETRY_MS = 60*1000;

    /**
     *  The plugin's own option in orchid.config, not Orchid's: what to do
     *  when every isolation group of Orchid carries streams.  1 (the
     *  default): use the shared circuits; 0: refuse the connection.
     */
    public static final String OPT_ISOLATION_FALLBACK = "PluginIsolationFallback";

    /**
     *  Options, in lower case, that keep the user from what they want to
     *  avoid: a direct connection to Tor, or some relays.  Skipping a bad
     *  one would do just that, so Orchid is not started instead.
     */
    private static final Set<String> MUST_BE_READ = new HashSet<String>(Arrays.asList(new String[] {
        "usebridges", "entrynodes", "exitnodes", "excludenodes", "excludeexitnodes"
    }));
    private volatile boolean _isolationFallback = true;
    private final java.util.concurrent.atomic.AtomicLong _unisolated = new java.util.concurrent.atomic.AtomicLong();

    /** the console's query parameter that shows the destinations of streams */
    public static final String PARAM_DESTINATIONS = "destinations";
    /** the query of the console page that shows them */
    public static final String SHOW_DESTINATIONS = "?" + PARAM_DESTINATIONS + "=1";

    /**
     *  Instantiation only. Caller must call startup().
     *
     *  @param mgr may be null
     *  @param args one arg, the plugin directory, which holds orchid.config,
     *              geoip/ and Orchid's data directory data/;
     *              if empty or null, ~/.orchid is the data directory
     */
    public OrchidController(I2PAppContext context, ClientAppManager mgr, String[] args) {
        _state = UNINITIALIZED;
        _context = context;
        _mgr = mgr;
        _log = _context.logManager().getLog(OrchidController.class);
        if (args == null || args.length <= 0)
            _configDir = new File(System.getProperty("user.home"), DEFAULT_CONFIG_DIR);
        else if (args.length >= 1)
            _configDir = new File(args[0], "data");
        else
            throw new IllegalArgumentException("Usage: OrchidController [configDir]");
        _configFile = new File(_configDir.getParentFile(), CONFIG_FILE);
        _state = INITIALIZED;
    }		

    public void initializationProgress(String message, int percent) {
        if (_log.shouldLog(Log.INFO))
            _log.info(message + ' ' + percent + '%');
    }

    /**
     *  From Orchid, once bootstrapped: register as the router's outproxy.
     *  Ignored if the plugin was stopped meanwhile.
     */
    public synchronized void initializationCompleted() {
        if (_state != STARTING) {
            if (_log.shouldLog(Log.INFO))
                _log.info("Orchid bootstrapped in state " + _state + ", not registering");
            return;
        }
        changeState(RUNNING);
        if (_mgr != null && !register()) {
            _log.error("Another outproxy is registered with the router: I2PTunnel will not use Orchid until it leaves");
            _retry = new RegisterRetry();
            _retry.schedule(REGISTER_RETRY_MS);
            return;
        }
        if (_log.shouldLog(Log.INFO))
            _log.info("Orchid plugin ready");
    }

    /**
     *  Register as the outproxy.  An earlier instance of this plugin that
     *  is still registered (left behind when the plugin was updated or its
     *  webapp restarted, in another class loader) is stopped and replaced:
     *  it is not the one the user has now.
     *
     *  @return success
     */
    private synchronized boolean register() {
        if (_mgr.register(this))
            return true;
        ClientApp other = _mgr.getRegisteredApp(REGISTERED_NAME);
        if (other == this)
            return true;
        if (other == null)
            // it left meanwhile
            return _mgr.register(this);
        if (!other.getClass().getName().equals(OrchidController.class.getName()))
            return false;
        _log.warn("Replacing an earlier instance of the Orchid plugin, in state " + other.getState());
        try {
            // unregisters it and closes its Tor client
            other.shutdown(null);
        } catch (Throwable t) {
            _log.warn("Error stopping the earlier instance of the Orchid plugin", t);
        }
        _mgr.unregister(other);
        return _mgr.register(this);
    }

    /**
     *  While RUNNING and not registered, because another outproxy was:
     *  try again, until it has left.
     */
    private class RegisterRetry extends SimpleTimer2.TimedEvent {
        public RegisterRetry() {
            super(_context.simpleTimer2());
        }

        public void timeReached() {
            synchronized (OrchidController.this) {
                if (_retry != this || OrchidController.this._state != RUNNING)
                    return;
                if (isRegistered() || register()) {
                    _retry = null;
                    if (_log.shouldLog(Log.INFO))
                        _log.info("Orchid plugin registered as the outproxy");
                } else {
                    schedule(REGISTER_RETRY_MS);
                }
            }
        }
    }

    /**
     *  The class of the app registered as the outproxy, if not this one,
     *  for the console; null if none.
     */
    public String getOtherRegisteredClass() {
        if (_mgr == null)
            return null;
        ClientApp app = _mgr.getRegisteredApp(REGISTERED_NAME);
        if (app == null || app == this)
            return null;
        return app.getClass().getName();
    }

    /**
     *  Whether this is the outproxy that I2PTunnel uses:
     *  running, and registered under the outproxy name.
     */
    public boolean isRegistered() {
        return _mgr != null && _mgr.getRegisteredApp(REGISTERED_NAME) == this;
    }

    /**
     *  Whether another app is registered under the outproxy name.
     */
    public boolean isOtherRegistered() {
        if (_mgr == null)
            return false;
        ClientApp app = _mgr.getRegisteredApp(REGISTERED_NAME);
        return app != null && app != this;
    }

    /**
     *  ClientApp interface
     *  @throws IllegalArgumentException if unable to load config from file
     */
    public synchronized void startup() {
        createConfigFile();
        if (_state != INITIALIZED && _state != STOPPED)
            throw new IllegalStateException();
        _startProblem = null;
        if (!OrchidLibrary.isUsable()) {
            // an Orchid on the router's own class path goes before the plugin's
            _startProblem = "The router loaded Orchid " + Tor.getFullVersion() +
                            ", which is too old for this plugin. Restart the router; if that does not help, " +
                            "look for another Orchid on the router's class path.";
            IllegalStateException ise = new IllegalStateException(_startProblem);
            changeState(START_FAILED, ise);
            throw ise;
        }
        changeState(STARTING);
        if (_log.shouldLog(Log.INFO))
            _log.info("Starting Orchid plugin...");

        try {
            _logger = new OrchidLogHandler(_context);
            _client = new TorClient();
            String unsafe = configure(_client.getConfig(), true);
            if (unsafe != null)
                throw new IllegalArgumentException(CONFIG_FILE + ": " + unsafe);
            _client.addInitializationListener(this);
            _client.start();
        } catch (RuntimeException | Error t) {
            // TorException extends RuntimeException; an Error, such as a
            // class that cannot be loaded, would leave the state at STARTING
            if (_client != null) {
                _client.close();
                _client = null;
            }
            if (_logger != null) {
                _logger.close();
                _logger = null;
            }
            // such as an entry of ExitNodes that Orchid cannot read
            _startProblem = t instanceof Exception && t.getMessage() != null ? t.getMessage() : t.toString();
            changeState(START_FAILED, t instanceof Exception ? (Exception) t : new Exception(t));
            throw t;
        }
        if (_mgr != null) {
            // Don't register until initializationCompleted()
            //_mgr.register(this);
            // RouterAppManager registers its own shutdown hook
        } else {
            _context.addShutdownTask(new Shutdown());
        }
    }

    /**
     *  ClientApp interface
     */
    public ClientAppState getState() {
        return _state;
    }

    /**
     *  ClientApp interface
     */
    public String getName() {
        return REGISTERED_NAME;
    }

    /**
     *  ClientApp interface
     */
    public String getDisplayName() {
        return REGISTERED_NAME;
    }

    /**
     *
     */
    private void changeState(ClientAppState state) {
        changeState(state, null);
    }

    /**
     *
     */
    private synchronized void changeState(ClientAppState state, Exception e) {
        _state = state;
        if (_mgr != null)
            _mgr.notify(this, state, null, e);
    }

    /**
     *
     */
    private class Shutdown implements Runnable {
        public void run() {
            shutdown();
        }
    }

    /**
     *  ClientApp interface
     */
    public void shutdown(String[] args) {
        shutdown();
    }

    /**
     *  Stop everything.
     *
     *  Orchid is closed outside the lock, so that its threads, which
     *  may be calling initializationCompleted(), are not held up while
     *  close() waits for them.
     */
    public void shutdown() {
        TorClient client;
        OrchidLogHandler logger;
        synchronized (this) {
            if (_state != STARTING && _state != RUNNING)
                return;
            changeState(STOPPING);
            if (_log.shouldLog(Log.INFO))
                _log.info("Stopping Orchid plugin...");
            if (_retry != null) {
                _retry.cancel();
                _retry = null;
            }
            // only if registered as this app
            if (_mgr != null)
                _mgr.unregister(this);
            client = _client;
            logger = _logger;
            _client = null;
            _logger = null;
        }
        if (client != null) {
            client.removeInitializationListener(this);
            // stops Orchid and waits a few seconds for its threads,
            // so that their last messages still go to the router log
            client.close();
        }
        if (logger != null)
            logger.close();
        changeState(STOPPED);
        if (_log.shouldLog(Log.INFO))
            _log.info("Orchid plugin stopped");
    }

    /**
     *  Outproxy interface: open a connection through Tor.
     *
     *  The host name goes to the exit unresolved, so that it is never
     *  looked up locally.  I2P names (.i2p) are refused: they mean
     *  nothing on the clearnet and would only tell the exit what was
     *  asked for.  Internal addresses (localhost, private and link-local
     *  addresses, in any form) are refused by Orchid, with
     *  ClientRejectInternalAddresses (on by default).  Onion services
     *  (v3 .onion names) are reached as other hosts.
     *
     *  With IsolateDestAddr (on by default in the plugin), each
     *  destination host gets circuits of its own, as I2PTunnel sends no
     *  credentials that could isolate its clients from each other.
     *  The returned socket honors setSoTimeout().
     */
    public Socket connect(String host, int port) throws IOException {
        String name = normalizeHost(host);
        if (name.isEmpty())
            throw new IOException("no host");
        if (port <= 0 || port > 65535)
            throw new IOException("bad port: " + port);
        String lc = name.toLowerCase(Locale.US);
        if (lc.equals("i2p") || lc.endsWith(".i2p"))
            throw new IOException("I2P host names are not sent to Tor");
        ClientAppState state = _state;
        if (state != RUNNING)
            throw new IOException("Cannot connect in state " + state);
        TorClient client;
        synchronized (this) {
            client = _client;
        }
        if (client == null)
            throw new IOException("Orchid is not running");
        TorConfig tc = client.getConfig();
        if (_log.shouldLog(Log.DEBUG)) {
            // the router log is no more private than Orchid's
            _log.debug("Connecting to " + (tc.getSafeLogging() ? "[scrubbed]" : name + ':' + port));
        }
        String key = tc.getIsolateDestAddr() ? DEST_KEY_PREFIX + lc : null;
        try {
            return client.getSocketFactory(key).createSocket(name, port);
        } catch (ConnectException ce) {
            // since Orchid 3.4.0, the refusal has a type of its own
            if (key == null || !(ce.getCause() instanceof IsolationLimitException))
                throw ce;
            if (!_isolationFallback) {
                if (_log.shouldLog(Log.INFO))
                    _log.info("Too many hosts at once to isolate each; refused, as " + OPT_ISOLATION_FALLBACK + "=0");
                throw ce;
            }
            _unisolated.incrementAndGet();
            // All of Orchid's isolation groups carry streams (a page that
            // loads from many hosts at once): use the shared circuits
            // rather than fail.
            if (_log.shouldLog(Log.INFO))
                _log.info("Too many hosts at once to isolate each; connecting without isolation");
            return client.getSocketFactory((String) null).createSocket(name, port);
        } catch (IOException ioe) {
            throw ioe;
        } catch (RuntimeException e) {
            IOException ioe = new IOException("connect error", e);
            if (_log.shouldLog(Log.DEBUG))
                _log.debug("Error connecting", e);
            throw ioe;
        }
    }

    /**
     *  The host as I2PTunnel gives it, without surrounding spaces and
     *  without one final dot: "example.com." and "example.com" are the
     *  same host, for the .i2p check and for isolation.
     *
     *  @return "" if there is none, or more than one dot at the end
     */
    static String normalizeHost(String host) {
        if (host == null)
            return "";
        String rv = host.trim();
        if (rv.endsWith(".") && rv.length() > 1)
            rv = rv.substring(0, rv.length() - 1);
        // Orchid takes off one dot more: "example.i2p.." would pass the
        // .i2p check and go to the exit as "example.i2p"
        if (rv.endsWith("."))
            return "";
        return rv;
    }

    /**
     *  The configuration of the running Orchid, or else what it would be
     *  with orchid.config as it is now.
     */
    public synchronized TorConfig getConfig() {
        if (_client != null)
            return _client.getConfig();
        TorConfig tc = new TorConfigImpl();
        configure(tc, false);
        return tc;
    }

    /**
     *  What was skipped in orchid.config when it was last read:
     *  unknown, obsolete or bad options.
     *  The messages hold no bridge lines or passwords.
     */
    public List<String> getConfigProblems() {
        return _configProblems;
    }

    public File getConfigFile() {
        return _configFile;
    }

    /**
     *  The plugin's defaults, then orchid.config.
     *
     *  @param log whether to log what orchid.config holds and what was skipped
     *  @return why Orchid must not be started with it, or null
     */
    private String configure(TorConfig tc, boolean log) {
        tc.setDataDirectory(_configDir);
        // I2PTunnel cannot isolate its clients by credentials, as Tor
        // Browser does; isolate by destination host instead
        tc.setIsolateDestAddr(true);
        File geoip = new File(_configFile.getParentFile(), GEOIP_FILE);
        if (geoip.exists())
            tc.setGeoipFile(geoip);
        // after the defaults above, so that orchid.config may override them
        return loadConfig(tc, log);
    }

    /**
     *  Set tc from orchid.config, if there is one.
     *  Option names and values are those of TorConfigProperties
     *  (Tor's names, case insensitive; values as in a torrc).
     *
     *  @return why Orchid must not be started with it, or null
     */
    private String loadConfig(TorConfig tc, boolean log) {
        if (!_configFile.exists()) {
            _configProblems = Collections.emptyList();
            return null;
        }
        List<String> problems = new ArrayList<String>();
        Map<String, String> options;
        String unsafe;
        try {
            options = new LinkedHashMap<String, String>();
            unsafe = readConfigFile(_configFile, options, problems);
        } catch (IOException ioe) {
            // it may ask for bridges
            String problem = "cannot read the file: " + ioe;
            _configProblems = Collections.singletonList(problem);
            if (log && _log.shouldLog(Log.WARN))
                _log.warn(CONFIG_FILE + ": " + problem);
            return problem;
        }
        boolean fallback = true;
        String v = options.remove(OPT_ISOLATION_FALLBACK.toLowerCase(Locale.US));
        if (v != null) {
            if (v.equals("0"))
                fallback = false;
            else if (!v.equals("1"))
                problems.add(OPT_ISOLATION_FALLBACK + ": not 0 or 1, left at 1");
        }
        _isolationFallback = fallback;
        if (log && _log.shouldLog(Log.INFO))
            _log.info("Loading " + options.size() + " Orchid configuration options");
        // unknown, obsolete and bad options are skipped and reported here;
        // bridge lines and passwords are not repeated in the messages
        for (Map.Entry<String, String> e : options.entrySet()) {
            List<String> p = TorConfigProperties.apply(tc, Collections.singletonMap(e.getKey(), e.getValue()));
            problems.addAll(p);
            if (unsafe == null && !p.isEmpty() && MUST_BE_READ.contains(e.getKey()))
                unsafe = p.get(0);
        }
        if (unsafe == null && tc.getUseBridges() && tc.getBridges().isEmpty())
            // Orchid would wait for one without a word
            unsafe = "UseBridges is 1, but there is no bridge line that can be used" +
                     (problems.isEmpty() ? "" : ": " + problems);
        _configProblems = Collections.unmodifiableList(problems);
        if (log) {
            for (String problem : problems) {
                if (_log.shouldLog(Log.WARN))
                    _log.warn("Orchid configuration: " + problem);
            }
        }
        return unsafe;
    }

    /**
     *  A new install has no orchid.config yet: copy the commented default
     *  shipped with the plugin, so that the user has one to edit.  Never
     *  replaces an existing file.
     */
    private void createConfigFile() {
        if (_configFile.exists())
            return;
        File dflt = new File(_configFile.getParentFile(), DEFAULT_CONFIG_FILE);
        if (!dflt.exists())
            return;
        try {
            java.nio.file.Files.copy(dflt.toPath(), _configFile.toPath());
            if (_log.shouldLog(Log.INFO))
                _log.info("Created " + _configFile + " from " + DEFAULT_CONFIG_FILE);
        } catch (IOException ioe) {
            _log.warn("Could not create " + _configFile, ioe);
        }
    }

    /**
     *  orchid.config: name=value lines, in UTF-8; lines that start with
     *  # or ; are comments.  Unlike DataHelper.loadProps(), a # later in
     *  a line is kept, as bridge lines may hold one (a webtunnel URL with
     *  a fragment), and cutting them short would go unnoticed.
     *
     *  Names are without regard to case.  Of an option given twice, the
     *  last one counts, as in Tor, but every bridge does, also if all are
     *  named "bridge", as in a torrc.
     *
     *  @param options out: in lower case, in the order of the file
     *  @param problems out: what was skipped, without the text of the
     *         line, which may be a bridge line
     *  @return why Orchid must not be started with it, or null
     */
    static String readConfigFile(File f, Map<String, String> options, List<String> problems) throws IOException {
        String unsafe = null;
        int bridges = 0;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            int n = 0;
            while ((line = in.readLine()) != null) {
                n++;
                if (n == 1 && line.startsWith("\uFEFF"))
                    line = line.substring(1);
                line = line.trim();
                if (line.isEmpty() || line.charAt(0) == '#' || line.charAt(0) == ';')
                    continue;
                int split = line.indexOf('=');
                String name = split > 0 ? line.substring(0, split).trim().toLowerCase(Locale.US) : "";
                // "ExitNodes {de}" as in a torrc, or "Bridge obfs4 ... cert=...",
                // where the = is not the one after the name
                if (name.isEmpty() || name.indexOf(' ') >= 0 || name.indexOf('\t') >= 0) {
                    String problem = "line " + n + ": not of the form name=value";
                    problems.add(problem);
                    if (unsafe == null && MUST_BE_READ.contains(line.split("[\\s=]", 2)[0].toLowerCase(Locale.US)))
                        unsafe = problem;
                    continue;
                }
                String value = line.substring(split + 1).trim();
                if (name.matches("bridge(\\.[0-9]+)?")) {
                    // a bad one is reported by this name
                    if (!value.isEmpty())
                        options.put("bridge." + (++bridges), value);
                } else if (options.put(name, value) != null) {
                    problems.add("line " + n + ": " + name + " was given before; this one counts");
                }
            }
        }
        return unsafe;
    }

    /** Why Orchid was not started, as plain text, or null */
    public String getStartProblem() {
        return _startProblem;
    }

    /** Whether the plugin uses shared circuits at the limit of isolation groups */
    public boolean getIsolationFallback() {
        return _isolationFallback;
    }

    /** How many connections went over shared circuits at the limit, since the start */
    public long getUnisolatedCount() {
        return _unisolated.get();
    }

    /**
     *  Bootstrap, traffic, circuits and entry guards, as complete HTML tables.
     *
     *  @param askedForDestinations whether the user asked to see the
     *         destinations of streams, which are hidden while SafeLogging is on
     */
    public void renderStatusHTML(PrintWriter out, boolean askedForDestinations) throws IOException {
        TorClient client;
        synchronized (this) {
            client = _client;
        }
        if (client == null)
            StatusRenderer.renderStopped(out);
        else
            new StatusRenderer(client, askedForDestinations).render(out);
    }

}
    
