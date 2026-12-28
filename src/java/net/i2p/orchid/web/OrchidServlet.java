package net.i2p.orchid.web;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.servlet.ServletConfig;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import com.subgraph.orchid.Tor;
import com.subgraph.orchid.TorConfig;
import com.subgraph.orchid.config.TorConfigProperties;

import net.i2p.I2PAppContext;
import net.i2p.app.ClientAppManager;
import net.i2p.app.ClientAppState;
import net.i2p.data.DataHelper;
import net.i2p.orchid.OrchidController;
import net.i2p.util.I2PAppThread;
import net.i2p.util.Log;
import net.i2p.util.Translate;

/**
 *  The plugin's console page, /orchid/, and the start and stop of Orchid
 *  with the webapp.  GET only: the page changes nothing.
 *  Its images, styles and scripts, under resources/, are served by the
 *  router's Jetty.
 */
public class OrchidServlet extends HttpServlet {
    private final I2PAppContext _context;
    private final Log _log;
    /** generally "/orchid" */
    private String _contextPath;
    /** generally "orchid" */
    private String _contextName;
    private volatile OrchidController _manager;
    /** false once destroyed; guarded by _startLock */
    private boolean _isRunning;
    /** so that Orchid is not started after destroy() */
    private final Object _startLock = new Object();
    private static long _nonce;
    
    private static final String DEFAULT_NAME = "orchid";
    public static final String PROP_CONFIG_FILE = "orchid.configFile";
    private static final String DOCTYPE = "<!DOCTYPE HTML>\n";
    private static final String FOOTER = "</div>\n<span id=\"endOfPage\" data-iframe-height></span>\n</body>\n</html>";
    private static final String BUNDLE = "net.i2p.orchid.messages";
    private static final String RESOURCES = "/orchid/resources/";
    /**
     *  Styles may be inline (style attributes, the noscript block); scripts
     *  may not.  Images are the plugin's and the console's flags.
     */
    private static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; " +
                                      "img-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'none'; " +
                                      "form-action 'none'; frame-ancestors 'self'";
    private static final String TOR_MANUAL = "https://gitlab.torproject.org/tpo/core/tor/-/blob/main/doc/man/tor.1.txt";

    /**
     *  Orchid options that do not apply to the plugin: it opens no SOCKS
     *  port, and sets the data directory and the geoip file itself.
     */
    private static final Set<String> HIDDEN_OPTIONS = new HashSet<String>(Arrays.asList(new String[] {
        "DataDirectory", "GeoipFile", "SocksListenAddress", "SocksTimeout",
        "SocksPassword", "SafeSocks", "WarnUnsafeSocks", "TestingTorNetwork"
    }));
 
    public OrchidServlet() {
        super();
        _context = I2PAppContext.getGlobalContext();
        _log = _context.logManager().getLog(OrchidServlet.class);
    }

    @Override
    public void init(ServletConfig cfg) throws ServletException {
        super.init(cfg);
        String cpath = getServletContext().getContextPath();
        _contextPath = cpath.isEmpty() ? "/" : cpath;
        _contextName = cpath.isEmpty() ? DEFAULT_NAME : cpath.substring(1).replace("/", "_");
        _nonce = _context.random().nextLong();
        synchronized (_startLock) {
            _isRunning = true;
        }
        (new Starter()).start();
    }
    
    /**
     *  Wait for the ClientAppManager
     */
    private class Starter extends I2PAppThread {
        public Starter() {
            super("Orchid Starter");
        }

        public void run() {
            try {
                run2();
            } catch (Throwable t) {
                // class problems, old router version, ...
                _log.error("Unable to start Orchid", t);
            }
        }

        private void run2() {
            File f = new File(_context.getConfigDir(), "plugins");
            f = new File(f, _contextName);
            String[] args = new String[] { f.toString() };
            while (true) {
                synchronized (_startLock) {
                    if (!_isRunning)
                        return;
                    ClientAppManager cam = _context.clientAppManager();
                    if (cam != null) {
                        // destroy() waits for this, then stops it
                        OrchidController c = new OrchidController(_context, cam, args);
                        _manager = c;
                        c.startup();
                        return;
                    }
                }
                try {
                    Thread.sleep(10*1000);
                } catch (InterruptedException ie) {}
            }
        }
    }

    @Override
    public void destroy() {
        OrchidController c;
        synchronized (_startLock) {
            _isRunning = false;
            c = _manager;
        }
        if (c != null)
            c.shutdown();
        super.destroy();
    }

    /**
     *  The page.  POST, PUT and DELETE get 405 from HttpServlet.
     */
    @Override
    public void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        resp.setHeader("X-Frame-Options", "SAMEORIGIN");
        // the page shows the circuits and guards in use: keep it out of
        // caches, and do not tell the sites it links to where it was
        resp.setHeader("Cache-Control", "no-store");
        resp.setHeader("Referrer-Policy", "no-referrer");
        resp.setHeader("X-Content-Type-Options", "nosniff");
        // scripts only from the plugin's own files; the page has no inline
        // script and no form, and is not to be framed by other sites
        resp.setHeader("Content-Security-Policy", CSP);
        boolean askedForDestinations = "1".equals(req.getParameter(OrchidController.PARAM_DESTINATIONS));

        req.setCharacterEncoding("UTF-8");
        resp.setCharacterEncoding("UTF-8");
        resp.setContentType("text/html; charset=UTF-8");
        
        PrintWriter out = resp.getWriter();
        out.write(DOCTYPE + "<html>\n<head>\n<meta charset=\"utf-8\">\n<title>");
        out.write(_t("Orchid Tor Client"));
        out.write("</title>\n");
        out.write("<link rel=\"icon\" href=\"" + RESOURCES + "images/favicon.png\">\n");
        out.write("<link href=\"" + RESOURCES + "orchid.css\" rel=\"stylesheet\" type=\"text/css\">\n");
        out.write("<noscript><style>.script, #expand, #collapse {display: none !important;} " +
                   "#configuration {display: table !important;} *::selection {color: #fff; background: #77f;}" +
                   ".node:active {cursor: text;}</style></noscript>\n");
        out.write("</head>\n");
        out.write("<body id=\"orchid\">\n<div id=\"container\">\n<table id=\"main\" width=\"100%\">\n" +
                  "<thead><tr><th id=\"title\" align=\"left\">Orchid Tor Client</th></tr></thead>\n");
        out.write("<tbody>\n<tr><td>\n<hr>\n<table id=\"status\" width=\"100%\">\n<tr class=\"subtitle\">" +
                  "<th width=\"33%\">Status</th><th width=\"34%\">Registered with I2P</th><th width=\"33%\">Orchid Version</th></tr>\n");
        out.write("<tr><td align=\"center\">");
        OrchidController c = _manager;
        if (c != null) {
            ClientAppState state = c.getState();
            if (state == ClientAppState.RUNNING)
                out.write("<span id=\"running\">Running</span>");
            else if (state == ClientAppState.STARTING)
                out.write("<span id=\"starting\">Starting...</span>");
            else
                out.write(state.toString());
        } else {
            out.write("Not initialized");
        }
        out.write("</td><td align=\"center\">");
        if (c == null) {
            out.write("<span id=\"notregistered\">No</span>");
        } else if (c.isRegistered()) {
            out.write("<span id=\"registered\">Yes</span>");
        } else if (c.isOtherRegistered()) {
            out.write("<span id=\"notregistered\" title=\"I2PTunnel uses the other one\">No: another outproxy is registered</span>");
        } else if (c.getState() == ClientAppState.STARTING) {
            out.write("<span id=\"starting\">In progress...</span>");
        } else {
            out.write("<span id=\"notregistered\">No</span>");
        }
        out.write("</td>" +
                  "<td  align=\"center\">" +
                  DataHelper.escapeHTML(Tor.getFullVersion()) + "</td></tr>\n</table>\n</td></tr>\n");
        if (c == null || !c.isRegistered())
            out.write(outproxyWarning(c));
        if (c != null) {
            out.write("<!-- Circuit Status -->\n<tr><th id=\"circuitstatus\" align=\"left\">Circuit Status&nbsp;" +
                      "<span id=\"refresh\" style=\"float: right;\"><a href=\"" +
                      (askedForDestinations ? OrchidController.SHOW_DESTINATIONS : ".") +
                      "\">Refresh</a></span></th></tr>\n");
            out.write("<tr><td>\n<hr>\n");
            c.renderStatusHTML(out, askedForDestinations);
            out.write("</td></tr>\n<!-- end Circuit Status -->\n");
            TorConfig tc = c.getConfig();
            out.write("<tr id=\"configsection\"><td>\n<hr>\n<div id=\"configtitle\"><b>Configuration Parameters</b>&nbsp;\n" +
                          "<a class=\"script\" id=\"expand\" href=\"#\"><img alt=\"Expand\" src=\"/orchid/resources/images/expand.png\" title=\"Expand\"></a>\n" +
                          "<a class=\"script\" id=\"collapse\" href=\"#\"><img alt=\"Collapse\" src=\"/orchid/resources/images/collapse.png\" title=\"Collapse\"></a></div>\n");
            out.write(getHTMLConfig(tc, c));
            out.write("</td></tr>\n");
        }
        out.write("</tbody>\n</table>\n");
        out.write("<script src=\"" + RESOURCES + "ajaxRefresh.js\" type=\"application/javascript\"></script>\n");
        out.write("<script src=\"" + RESOURCES + "toggleConfig.js\" type=\"application/javascript\"></script>\n");
        out.write(FOOTER);
    }

    /**
     *  What happens while Orchid is not the registered outproxy:
     *  I2PTunnel quietly uses the I2P outproxies of the tunnel instead.
     */
    private static String outproxyWarning(OrchidController c) {
        StringBuilder buf = new StringBuilder(1024);
        buf.append("<tr><td class=\"notice\" id=\"outproxywarning\"><b>Not using Tor yet.</b> ");
        if (c == null || c.getState() == ClientAppState.STARTING)
            buf.append("I2PTunnel uses Orchid once it has bootstrapped. ");
        else if (c.getStartProblem() != null)
            buf.append("Orchid did not start: ").append(DataHelper.escapeHTML(c.getStartProblem()))
               .append(" <br>After a change to <code>orchid.config</code>, stop and start the plugin. ");
        else if (c.isOtherRegistered()) {
            String other = c.getOtherRegisteredClass();
            buf.append("Another outproxy plugin is registered with the router");
            if (other != null)
                buf.append(" (<code>").append(DataHelper.escapeHTML(other)).append("</code>)");
            buf.append(", and I2PTunnel uses that one. Orchid tries again every minute. ");
        } else if (c.getState() == ClientAppState.RUNNING)
            // another outproxy was registered when Orchid bootstrapped, and has left since
            buf.append("Orchid runs, and registers as the outproxy within a minute. ");
        else
            buf.append("Orchid is not running. ");
        buf.append("Until then, client tunnels with <i>Use Outproxy Plugin</i> reach the clearnet " +
                   "through the outproxies configured for them, which are I2P outproxies, not Tor, " +
                   "or fail if they have none. To use Tor only, clear <i>Outproxies</i> and <i>SSL Outproxies</i> " +
                   "of those tunnels in the <a href=\"/i2ptunnelmgr\">Hidden Services Manager</a>.");
        buf.append("</td></tr>\n");
        return buf.toString();
    }

    /**
     *  The options of Orchid that apply to the plugin, with their values.
     *  Values that differ from Orchid's defaults are marked; secrets
     *  (bridge lines) are not shown.
     */
    private static String getHTMLConfig(TorConfig tc, OrchidController c) {
        File configFile = c.getConfigFile();
        List<String> problems = c.getConfigProblems();
        StringBuilder buf = new StringBuilder(8192);
        buf.append("<hr>\n<table id=\"configuration\" width=\"100%\">\n");
        buf.append("<tr><td class=\"notice\" colspan=\"3\">");
        buf.append("The configuration is stored in <code>").append(DataHelper.escapeHTML(configFile.toString())).append("</code>. " +
                   "Changes take effect when the plugin is restarted. " +
                   "The options are those of Tor; see the <a href=\"" + TOR_MANUAL + "\" target=\"_blank\">Tor manual</a>. " +
                   "Values in bold differ from Orchid's defaults.");
        buf.append("</td></tr>\n");
        if (!problems.isEmpty()) {
            buf.append("<tr><td class=\"notice\" colspan=\"3\"><b>Skipped in the configuration file:</b><ul>\n");
            for (String problem : problems) {
                buf.append("<li>").append(DataHelper.escapeHTML(problem)).append("</li>\n");
            }
            buf.append("</ul></td></tr>\n");
        }
        buf.append("<tr><th align=\"left\">Option</th><th align=\"left\">Value <i>(default)</i></th><th align=\"left\" width=\"50%\">Notes</th></tr>\n");
        // the plugin's own option, first
        boolean fallback = c.getIsolationFallback();
        buf.append("<tr><td>").append(OrchidController.OPT_ISOLATION_FALLBACK).append("</td><td>")
           .append(fallback ? "<code>1</code>" : "<b><code>0</code></b> <span class=\"nowrap\"><i>(1)</i></span>")
           .append("</td><td>The plugin's own option. When every one of Orchid's isolation groups carries streams " +
                   "(a page loading from many hosts at once): 1 uses the shared circuits for the next host, " +
                   "0 refuses the connection, so that no two hosts share a circuit.");
        long shared = c.getUnisolatedCount();
        if (shared > 0)
            buf.append(" <b>").append(shared).append(shared == 1 ? " connection" : " connections").append(" went over shared circuits since the start.</b>");
        buf.append("</td></tr>\n");
        for (TorConfigProperties.Option o : TorConfigProperties.getOptions()) {
            if (HIDDEN_OPTIONS.contains(o.getName()))
                continue;
            boolean isDefault = o.isDefault(tc);
            buf.append("<tr><td>").append(o.getName()).append("</td><td>");
            if (!isDefault)
                buf.append("<b>");
            String v = o.getValue(tc);
            if (v.isEmpty()) {
                buf.append("<code>&nbsp;</code>");
            } else if (o.isSecret()) {
                // bridge lines, one per line
                int n = v.split("\n").length;
                buf.append("<i>").append(n).append(n == 1 ? " line" : " lines").append(", not shown</i>");
            } else {
                buf.append("<code>").append(DataHelper.escapeHTML(v)).append("</code>");
            }
            if (!isDefault) {
                buf.append("</b>");
                String d = o.getDefaultValue();
                if (!o.isSecret())
                    buf.append(" <span class=\"nowrap\"><i>(").append(d.isEmpty() ? "none" : DataHelper.escapeHTML(d)).append(")</i></span>");
            }
            buf.append("</td><td>").append(DataHelper.escapeHTML(o.getDescription()));
            if (o.getName().equals("IsolateDestAddr"))
                buf.append(" The plugin turns it on: each host reached through the outproxy gets circuits of its own.");
            if (o.getName().equals("Bridge"))
                buf.append(" See <a href=\"https://bridges.torproject.org\" target=\"_blank\">bridges.torproject.org</a>.");
            buf.append("</td></tr>\n");
        }
        buf.append("</table>\n");
        return buf.toString();
    }

    @Override
    protected void doTrace(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
    }

    /** translate */
    private String _t(String s) {
        return Translate.getString(s, _context, BUNDLE);
    }

    /** translate */
    private String _t(String s, Object o) {
        return Translate.getString(s, o, _context, BUNDLE);
    }

    /** translate */
    private String _t(String s, Object o, Object o2) {
        return Translate.getString(s, o, o2, _context, BUNDLE);
    }

    /** translate (ngettext) @since 0.7.14 */
    private String ngettext(String s, String p, int n) {
        return Translate.getString(n, s, p, _context, BUNDLE);
    }

    /** dummy for tagging */
    private static String ngettext(String s, String p) {
        return null;
    }

}
