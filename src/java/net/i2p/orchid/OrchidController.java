package net.i2p.orchid;
/*
 *  Copyright 2014 zzz (zzz@mail.i2p)
 *
 *  BSD License
 */

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import com.subgraph.orchid.CircuitInfo;
import com.subgraph.orchid.GuardInfo;
import com.subgraph.orchid.TorClient;
import com.subgraph.orchid.TorConfig;
import com.subgraph.orchid.TorInitializationListener;
import com.subgraph.orchid.config.TorConfigImpl;
import com.subgraph.orchid.config.TorConfigProperties;

import net.i2p.I2PAppContext;
import net.i2p.app.*;
import static net.i2p.app.ClientAppState.*;
import net.i2p.data.DataHelper;
import net.i2p.util.Log;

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
    /** what loadConfig() skipped in orchid.config, for the console */
    private volatile List<String> _configProblems = Collections.emptyList();

    private static final String DEFAULT_CONFIG_DIR = ".orchid";
    private static final String REGISTERED_NAME = Outproxy.NAME;
    private static final String CONFIG_FILE = "orchid.config";
    /** Tor's geoip database, relative to the plugin directory */
    private static final String GEOIP_FILE = "geoip/geoip.gz";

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

    public void initializationCompleted() {
        changeState(RUNNING);
        if (_mgr != null)
            _mgr.register(this);
        if (_log.shouldLog(Log.INFO))
            _log.info("Orchid plugin ready");
    }

    /**
     *  ClientApp interface
     *  @throws IllegalArgumentException if unable to load config from file
     */
    public synchronized void startup() {
        if (_state != INITIALIZED && _state != STOPPED)
            throw new IllegalStateException();
        changeState(STARTING);
        if (_log.shouldLog(Log.INFO))
            _log.info("Starting Orchid plugin...");

        try {
            _logger = new OrchidLogHandler(_context);
            _client = new TorClient();
            configure(_client.getConfig(), true);
            _client.addInitializationListener(this);
            _client.start();
        } catch (RuntimeException t) {
            // TorException extends RuntimeException
            if (_client != null) {
                _client.close();
                _client = null;
            }
            if (_logger != null) {
                _logger.close();
                _logger = null;
            }
            changeState(START_FAILED, t);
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
     *  Stop everything
     */
    public synchronized void shutdown() {
        if (_state != STARTING && _state != RUNNING)
            return;
        changeState(STOPPING);
        if (_log.shouldLog(Log.INFO))
            _log.info("Stopping Orchid plugin...");
        if (_mgr != null)
            _mgr.unregister(this);
        if (_client != null) {
            // stops Orchid and waits a few seconds for its threads,
            // so that their last messages still go to the router log
            _client.close();
            _client = null;
        }
        if (_logger != null) {
            _logger.close();
            _logger = null;
        }
        changeState(STOPPED);
        if (_log.shouldLog(Log.INFO))
            _log.info("Orchid plugin stopped");
    }

    public Socket connect(String host, int port) throws IOException {
        if (host.equals("127.0.0.1") || host.equals("localhost") ||
            host.toLowerCase(Locale.US).endsWith(".i2p"))
            throw new IOException("unsupported host: " + host);
        ClientAppState state = _state;
        if (state != RUNNING)
            throw new IOException("Cannot connect in state " + state);
        if (_log.shouldLog(Log.INFO))
            _log.info("Connecting to " + host + ':' + port);
        TorClient client;
        synchronized (this) {
            client = _client;
        }
        if (client == null)
            throw new IOException("Orchid is not running");
        try {
            // The host name goes to the exit unresolved;
            // the socket honors setSoTimeout()
            return client.getSocketFactory().createSocket(host, port);
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            IOException ioe = new IOException("connect error");
            ioe.initCause(e);
            if (_log.shouldLog(Log.DEBUG))
                _log.debug("Error connecting to " + host + ':' + port + "\n* Reason:" + ioe.getMessage());
            throw ioe;
        }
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
     */
    private void configure(TorConfig tc, boolean log) {
        tc.setDataDirectory(_configDir);
        File geoip = new File(_configFile.getParentFile(), GEOIP_FILE);
        if (geoip.exists())
            tc.setGeoipFile(geoip);
        // after the defaults above, so that orchid.config may override them
        loadConfig(tc, log);
    }

    /**
     *  Set tc from orchid.config, if there is one.
     *  Option names and values are those of TorConfigProperties
     *  (Tor's names, case insensitive; values as in a torrc).
     */
    private void loadConfig(TorConfig tc, boolean log) {
        if (!_configFile.exists()) {
            _configProblems = Collections.emptyList();
            return;
        }
        Properties p = new Properties();
        try {
            DataHelper.loadProps(p, _configFile);
        } catch (IOException ioe) {
            _configProblems = Collections.singletonList("Cannot read " + _configFile + ": " + ioe.getMessage());
            if (log && _log.shouldLog(Log.WARN))
                _log.warn("Error loading Orchid config file \n* Reason: " + ioe.getMessage());
            return;
        }
        if (log && _log.shouldLog(Log.INFO))
            _log.info("Loading " + p.size() + " Orchid configuration options");
        // unknown, obsolete and bad options are skipped and reported here;
        // bridge lines and passwords are not repeated in the messages
        List<String> problems = TorConfigProperties.apply(tc, p);
        _configProblems = Collections.unmodifiableList(problems);
        if (log) {
            for (String problem : problems) {
                if (_log.shouldLog(Log.WARN))
                    _log.warn("Orchid configuration: " + problem);
            }
        }
    }

    /**
     *  Circuits, entry guards and traffic, as preformatted text.
     *  A stopgap until the status page is rewritten for the new Orchid API.
     */
    public void renderStatusHTML(PrintWriter out) throws IOException {
        TorClient client;
        synchronized (this) {
            client = _client;
        }
        StringBuilder buf = new StringBuilder(4096);
        // the caller closes the table
        buf.append("<table id=\"circuitmon\" width=\"100%\">\n<tr><th align=\"left\">Circuit Monitor</th></tr>\n<tr><td><pre>");
        if (client == null) {
            buf.append("Orchid is not running.\n</pre></td></tr>\n");
            out.write(buf.toString());
            return;
        }
        buf.append("Bootstrap: ").append(client.getBootstrapPercent()).append("%\n\n");
        List<CircuitInfo> circuits = client.getCircuits();
        buf.append("Circuits (").append(circuits.size()).append("):\n");
        for (CircuitInfo ci : circuits) {
            buf.append("  ").append(DataHelper.escapeHTML(ci.toString())).append('\n');
        }
        List<GuardInfo> guards = client.getEntryGuards();
        buf.append("\nEntry guards (").append(guards.size()).append("):\n");
        for (GuardInfo gi : guards) {
            buf.append("  ").append(DataHelper.escapeHTML(gi.toString())).append('\n');
        }
        buf.append("\nTraffic: ").append(DataHelper.escapeHTML(client.getTrafficInfo().toString())).append('\n');
        buf.append("</pre></td></tr>\n");
        out.write(buf.toString());
    }

}
    
