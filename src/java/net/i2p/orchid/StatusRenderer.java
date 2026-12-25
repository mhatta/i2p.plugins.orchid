package net.i2p.orchid;

import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import com.subgraph.orchid.CircuitInfo;
import com.subgraph.orchid.GuardInfo;
import com.subgraph.orchid.RelayInfo;
import com.subgraph.orchid.StreamInfo;
import com.subgraph.orchid.TorClient;
import com.subgraph.orchid.TrafficInfo;

import net.i2p.data.DataHelper;

/**
 *  The status part of the console page: bootstrap and traffic, the
 *  circuits with their relays and streams, and the entry guards.
 *
 *  Everything comes from Orchid's snapshots for applications
 *  (TorClient#getCircuits() and friends), which do not change after they
 *  are taken.  The relays are shown to the user, never logged.  The
 *  destinations of streams tell what the user is reaching: while Orchid's
 *  SafeLogging is on (the default), they are hidden unless the user asks
 *  for them, as the console has no password and other local users may
 *  open it.
 *
 *  The markup follows what the dashboard of the Orchid fork produced for
 *  this plugin, so that orchid.css still applies.
 */
class StatusRenderer {

    /** relay search; the fingerprint is all it needs */
    private static final String RELAY_SEARCH = "https://metrics.torproject.org/rs.html#details/";
    /** the router console's flag images */
    private static final String FLAGS = "/flags.jsp?c=";
    /** the flag the console has for an unknown country */
    private static final String UNKNOWN_FLAG = "a0";

    private final int _bootstrapPercent;
    private final String _bootstrapMessage;
    private final boolean _dormant;
    private final TrafficInfo _traffic;
    private final List<CircuitInfo> _circuits;
    private final List<GuardInfo> _guards;
    private final boolean _usesBridges;
    /** SafeLogging is on: destinations are hidden unless asked for */
    private final boolean _safeLogging;
    /** the user asked for the destinations */
    private final boolean _askedForDestinations;
    /** seconds the local clock is ahead of the relays', or null if not known yet */
    private final Long _clockSkew;
    /** Tor needs the clock right to within about an hour */
    private static final long CLOCK_SKEW_WARN = 60*60;

    /**
     *  Takes the snapshots at once.
     *
     *  @param client running or starting
     *  @param askedForDestinations whether the user asked to see the
     *         destinations of streams; they are shown anyway with SafeLogging off
     */
    public StatusRenderer(TorClient client, boolean askedForDestinations) {
        this(client.getBootstrapPercent(), client.getBootstrapMessage(), client.isDormant(),
             client.getTrafficInfo(), client.getCircuits(), client.getEntryGuards(),
             client.getConfig().getUseBridges(), client.getConfig().getSafeLogging(),
             askedForDestinations, skew(client));
    }

    private static Long skew(TorClient client) {
        java.util.OptionalLong s = client.getClockSkew();
        return s.isPresent() ? Long.valueOf(s.getAsLong()) : null;
    }

    /** for tests */
    StatusRenderer(int bootstrapPercent, String bootstrapMessage, boolean dormant, TrafficInfo traffic,
                   List<CircuitInfo> circuits, List<GuardInfo> guards, boolean usesBridges,
                   boolean safeLogging, boolean askedForDestinations, Long clockSkew) {
        _bootstrapPercent = bootstrapPercent;
        _bootstrapMessage = bootstrapMessage;
        _dormant = dormant;
        _traffic = traffic;
        _circuits = circuits;
        _guards = guards;
        _usesBridges = usesBridges;
        _safeLogging = safeLogging;
        _askedForDestinations = askedForDestinations;
        _clockSkew = clockSkew;
    }

    private boolean showDestinations() {
        return !_safeLogging || _askedForDestinations;
    }

    /**
     *  Complete tables: the caller only puts them in its page.
     */
    public void render(PrintWriter out) throws IOException {
        StringBuilder buf = new StringBuilder(16 * 1024);
        renderOverview(buf);
        renderCircuits(buf);
        renderGuards(buf);
        out.write(buf.toString());
    }

    /**
     *  Not running: the empty circuit monitor, so that the page keeps its shape.
     */
    public static void renderStopped(PrintWriter out) throws IOException {
        out.write("<table id=\"circuitmon\" width=\"100%\">\n" +
                  "<tr><th colspan=\"4\" align=\"left\">Circuit Monitor</th></tr>\n" +
                  "<tr><td colspan=\"4\"><i>Orchid is not running.</i></td></tr>\n</table>\n");
    }

    private static void renderTraffic(StringBuilder buf, long streams, long total) {
        buf.append("<span title=\"Data of the connections made through the outproxy\">").append(size(streams))
           .append("</span> <span class=\"nowrap\" title=\"On all connections to relays, with Orchid's own traffic: " +
                   "bootstrap, directory, circuits and padding\">(").append(size(total)).append(" with Tor's own)</span>");
    }

    private void renderOverview(StringBuilder buf) {
        int percent = _bootstrapPercent;
        String message = _bootstrapMessage;
        TrafficInfo traffic = _traffic;
        buf.append("<table id=\"overview\" width=\"100%\">\n<tr class=\"subtitle\">" +
                   "<th align=\"left\">Bootstrap</th><th align=\"left\">Activity</th>" +
                   "<th align=\"left\">Received</th><th align=\"left\">Sent</th></tr>\n<tr><td>");
        buf.append(percent).append('%');
        if (message != null && !message.isEmpty() && percent < 100)
            buf.append(" <span class=\"nowrap\">(").append(DataHelper.escapeHTML(message)).append(")</span>");
        buf.append("</td><td>");
        if (_dormant)
            buf.append("<span title=\"No circuits are built in advance until the next request\">Dormant</span>");
        else
            buf.append("Active");
        // what the streams carried, and the cells that carried them, with all
        // their overhead and Orchid's own directory traffic
        buf.append("</td><td>");
        renderTraffic(buf, traffic.getStreamBytesRead(), traffic.getBytesRead());
        buf.append("</td><td>");
        renderTraffic(buf, traffic.getStreamBytesWritten(), traffic.getBytesWritten());
        buf.append("</td></tr>\n");
        Long skew = _clockSkew;
        if (skew != null && Math.abs(skew.longValue()) > CLOCK_SKEW_WARN) {
            long s = skew.longValue();
            buf.append("<tr><td class=\"notice\" colspan=\"4\" id=\"clockskew\"><b>The clock of this computer seems ")
               .append(DataHelper.formatDuration(Math.abs(s) * 1000)).append(s > 0 ? " ahead of" : " behind")
               .append(" the relays'.</b> Tor needs it right to within about an hour: set it right, or the consensus may be refused " +
                       "and obfs4 bridges fail.</td></tr>\n");
        }
        buf.append("</table>\n");
    }

    private void renderCircuits(StringBuilder buf) {
        // The other legs of conflux sets are circuits of their own as well:
        // shown under their set only.
        java.util.Set<String> legs = new java.util.HashSet<String>();
        for (CircuitInfo ci : _circuits) {
            for (List<RelayInfo> leg : ci.getConfluxLegs())
                legs.add(pathKey(leg));
        }
        List<CircuitInfo> circuits = new java.util.ArrayList<CircuitInfo>(_circuits.size());
        for (CircuitInfo ci : _circuits) {
            if (ci.isConflux() || ci.getStreamCount() > 0 || !legs.contains(pathKey(ci.getPath())))
                circuits.add(ci);
        }
        buf.append("<table id=\"circuitmon\" width=\"100%\">\n<tr><th colspan=\"4\" align=\"left\">Circuit Monitor");
        buf.append(" <span class=\"circuitcount\">").append(circuits.size()).append("</span>");
        if (_safeLogging) {
            // a link, not a form: it only changes what this page shows
            buf.append(" <span class=\"destinations\" style=\"float: right; font-weight: normal;\">");
            if (_askedForDestinations)
                buf.append("Destinations shown &middot; <a href=\".\">Hide</a>");
            else
                buf.append("<span title=\"Hidden while safeLogging is on, as other users of this computer may open the console\">" +
                           "Destinations hidden</span> &middot; <a href=\"").append(OrchidController.SHOW_DESTINATIONS).append("\">Show</a>");
            buf.append("</span>");
        }
        buf.append("</th></tr>\n");
        buf.append("<tr class=\"subtitle\"><th align=\"left\">#</th><th align=\"left\">Type</th>" +
                   "<th align=\"left\">State</th><th align=\"left\" width=\"50%\">Participants</th></tr>\n");
        if (circuits.isEmpty()) {
            buf.append("<tr><td colspan=\"4\"><i>No circuits.</i></td></tr>\n");
        }
        int n = 0;
        for (CircuitInfo ci : circuits) {
            n++;
            buf.append("<tr class=\"circuit\"><td>").append(n).append("</td><td>");
            renderPurpose(buf, ci.getPurpose());
            buf.append("</td><td>");
            renderState(buf, ci);
            buf.append("</td><td><span class=\"circuitcontainer\">");
            boolean first = true;
            for (RelayInfo r : ci.getPath()) {
                if (!first)
                    buf.append(" <span class=\"hidden\">-&gt; </span>");
                // the first hop is an entry guard, or a bridge
                renderRelay(buf, r, !first, first && _usesBridges);
                first = false;
            }
            buf.append("</span></td></tr>\n");
            // the other circuits of a conflux set, to the same exit
            for (List<RelayInfo> leg : ci.getConfluxLegs()) {
                buf.append("<tr class=\"conflux\"><td></td><td colspan=\"2\"><span title=\"Another circuit of the conflux set, to the same exit: the cells of the streams go over both\">Conflux leg</span></td><td><span class=\"circuitcontainer\">");
                boolean firstHop = true;
                for (RelayInfo r : leg) {
                    if (!firstHop)
                        buf.append(" <span class=\"hidden\">-&gt; </span>");
                    renderRelay(buf, r, !firstHop, firstHop && _usesBridges);
                    firstHop = false;
                }
                buf.append("</span></td></tr>\n");
            }
            for (StreamInfo si : ci.getStreams()) {
                renderStream(buf, si, showDestinations());
            }
        }
        buf.append("</table>\n");
    }

    /** the fingerprints of a path, to tell one circuit from another */
    private static String pathKey(List<RelayInfo> path) {
        StringBuilder buf = new StringBuilder(path.size() * 41);
        for (RelayInfo r : path)
            buf.append(r.getFingerprint()).append(',');
        return buf.toString();
    }

    private static void renderPurpose(StringBuilder buf, CircuitInfo.Purpose purpose) {
        switch (purpose) {
            case EXIT:
                buf.append("<span class=\"exit\">Exit</span>");
                break;
            case DIRECTORY:
                buf.append("<span class=\"directory\">Directory</span>");
                break;
            case INTERNAL:
                buf.append("<span class=\"internal\">Internal</span>");
                break;
            case ONION_SERVICE_DIRECTORY:
                buf.append("<span class=\"hiddenservice\">Onion Directory</span>");
                break;
            case ONION_SERVICE_INTRODUCTION:
                buf.append("<span class=\"hiddenservice\">Onion Introduction</span>");
                break;
            case ONION_SERVICE:
                buf.append("<span class=\"hiddenservice\">Onion Service</span>");
                break;
            default:
                buf.append(DataHelper.escapeHTML(purpose.toString()));
        }
    }

    private static void renderState(StringBuilder buf, CircuitInfo ci) {
        switch (ci.getState()) {
            case BUILDING:
                buf.append("Building");
                break;
            case OPEN:
                int dirty = ci.getSecondsDirty();
                if (dirty > 0)
                    buf.append("<span class=\"nowrap\" title=\"In use since its first stream\">Dirty: ")
                       .append(duration(dirty)).append("</span>");
                else
                    buf.append("<span class=\"nowrap\" title=\"Built, not used yet\">Clean</span>");
                break;
            case CLOSING:
                buf.append("<span title=\"Takes no new streams\">Closing</span>");
                break;
            case FAILED:
                buf.append("Failed");
                break;
            case CLOSED:
                buf.append("Closed");
                break;
            default:
                buf.append(DataHelper.escapeHTML(ci.getState().toString()));
        }
        int streams = ci.getStreamCount();
        if (streams > 0)
            buf.append(" <span class=\"nowrap\">(").append(streams).append(streams == 1 ? " stream" : " streams").append(")</span>");
        if (ci.isConflux())
            buf.append(" <span class=\"nowrap\" title=\"Its streams go over a conflux set of linked circuits to the same exit\">conflux</span>");
        if (ci.isIsolated())
            buf.append(" <span class=\"nowrap\" title=\"Used for one destination host (IsolateDestAddr) or one isolation key only\">isolated</span>");
    }

    /**
     *  A relay as the fork's dashboard showed it: flag, nickname linked to
     *  Relay Search, details in the tooltip, address for copying.
     *
     *  Entry guards are not linked: opening Relay Search from the user's
     *  usual browser would tell metrics.torproject.org, and anyone on the
     *  way, which guards this computer uses, and the guards narrow down
     *  who a Tor user is.  Their fingerprint is in the tooltip, to be
     *  looked up from Tor Browser if need be.
     *
     *  Bridges are as secret as the bridge lines, which the page does not
     *  show either: no address, port or fingerprint.
     *
     *  @param link whether to link the nickname to Relay Search;
     *              false for guards and the first hop of circuits
     *  @param isBridge the first hop of a circuit while bridges are used
     */
    private void renderRelay(StringBuilder buf, RelayInfo r, boolean link, boolean isBridge) {
        String cc = r.getCountryCode();
        // a bridge not in the consensus, as the first hop or elsewhere
        boolean bridge = isBridge || (_usesBridges && r.getVersion() == null && r.getFlags().isEmpty());
        String address = bridge ? null : r.getAddress();
        buf.append("<span class=\"nodecontainer\"><span class=\"hidden\">[</span><span class=\"node\">");
        // flag, with the country and address as its tooltip
        buf.append("<span class=\"flag\" data-country=\"");
        StringBuilder where = new StringBuilder();
        if (cc != null)
            where.append(countryName(cc));
        if (address != null) {
            if (where.length() > 0)
                where.append(" (").append(address).append(')');
            else
                where.append(address);
        }
        buf.append(where.length() > 0 ? DataHelper.escapeHTML(where.toString()) : "unknown");
        buf.append("\"><img height=\"11\" width=\"16\" alt=\"").append(cc != null ? DataHelper.escapeHTML(cc) : "??")
           .append("\" src=\"").append(FLAGS).append(flagCode(cc)).append("\"></span>");
        // nickname, with the version, bandwidth and flags as its tooltip
        String nickname = r.getNickname();
        String details = details(r);
        buf.append("<span class=\"nickname");
        if (nickname == null && details.isEmpty())
            buf.append(" unknown");
        buf.append('"');
        if (!details.isEmpty())
            buf.append(" data-ipv4=\"").append(DataHelper.escapeHTML(details)).append('"');
        buf.append('>');
        String fp = r.getFingerprint();
        String label = nickname != null ? nickname : (bridge ? "bridge" : fp.substring(0, 8));
        if (bridge) {
            // Relay Search lists bridges only by hashed fingerprint anyway
            buf.append("<span title=\"Bridge\">").append(DataHelper.escapeHTML(label)).append("</span>");
        } else if (!link) {
            buf.append("<span title=\"").append(fp).append(" (first hop or entry guard: not linked to Relay Search)")
               .append("\">").append(DataHelper.escapeHTML(label)).append("</span>");
        } else {
            buf.append("<a href=\"").append(RELAY_SEARCH).append(fp)
               .append("\" target=\"_blank\" rel=\"noreferrer noopener\" title=\"").append(fp)
               .append(" on Relay Search (metrics.torproject.org, an external site)\">")
               .append(DataHelper.escapeHTML(label)).append("</a>");
        }
        buf.append("</span>");
        if (address != null) {
            buf.append("<span class=\"hidden\"> (<b>").append(DataHelper.escapeHTML(address));
            if (r.getOrPort() > 0)
                buf.append(':').append(r.getOrPort());
            buf.append("</b>");
            if (!link)
                buf.append(' ').append(fp);
            buf.append(")</span>");
        }
        buf.append("</span><span class=\"hidden\">]</span></span>");
    }

    /** version • bandwidth • flags, or "" */
    private static String details(RelayInfo r) {
        StringBuilder buf = new StringBuilder(64);
        String version = r.getVersion();
        if (version != null)
            buf.append(version.replace("Tor ", ""));
        int bw = r.getBandwidth();
        if (bw >= 0) {
            if (buf.length() > 0)
                buf.append(" • ");
            // KB/s in the consensus
            buf.append(DataHelper.formatSize2(bw * 1024L, false)).append("B/s");
        }
        Set<String> flags = r.getFlags();
        if (!flags.isEmpty()) {
            if (buf.length() > 0)
                buf.append(" • ");
            boolean first = true;
            for (String f : flags) {
                if (!first)
                    buf.append(' ');
                first = false;
                buf.append(f);
            }
        }
        return buf.toString();
    }

    private static void renderStream(StringBuilder buf, StreamInfo si, boolean showDestination) {
        buf.append("<tr class=\"stream\"><td></td><td colspan=\"2\"><b class=\"target\" title=\"Target\">Target:</b> ");
        String host = si.getHost();
        StreamInfo.Kind kind = si.getKind();
        if (!showDestination && kind != StreamInfo.Kind.DIRECTORY && kind != StreamInfo.Kind.ONION_SERVICE) {
            buf.append(kind == StreamInfo.Kind.RESOLVE ? "<i>name lookup</i>" : "<i>hidden</i>");
            kind = null;
        }
        if (kind != null) switch (kind) {
            case DIRECTORY:
                buf.append("<i>directory request</i>");
                break;
            case ONION_SERVICE:
                buf.append("<i>onion service</i>");
                if (si.getPort() > 0)
                    buf.append(", port ").append(si.getPort());
                break;
            case RESOLVE:
                buf.append("<i>name lookup</i>");
                if (host != null)
                    buf.append(' ').append(DataHelper.escapeHTML(host));
                break;
            default:
                if (host != null)
                    buf.append(DataHelper.escapeHTML(host));
                else
                    buf.append("<i>unknown</i>");
                if (si.getPort() > 0)
                    buf.append(':').append(si.getPort());
        }
        buf.append("</td><td><span class=\"nowrap\" title=\"Received\"><b class=\"rx\">Received:</b> ")
           .append(size(si.getBytesReceived()))
           .append("</span> <span class=\"nowrap\" title=\"Sent\"><b class=\"tx\">Sent:</b> ")
           .append(size(si.getBytesSent()))
           .append("</span> <span class=\"nowrap\" title=\"Open for\">")
           .append(duration(si.getAgeMillis() / 1000))
           .append("</span></td></tr>\n");
    }

    private void renderGuards(StringBuilder buf) {
        List<GuardInfo> guards = _guards;
        buf.append("<table id=\"guards\" width=\"100%\">\n<tr><th colspan=\"4\" align=\"left\">Entry Guards</th></tr>\n");
        buf.append("<tr class=\"subtitle\"><th align=\"left\">Guard</th><th align=\"left\">Role</th>" +
                   "<th align=\"left\">Reachable</th><th align=\"left\">Sampled</th></tr>\n");
        if (guards.isEmpty()) {
            buf.append("<tr><td colspan=\"4\"><i>");
            if (_usesBridges)
                buf.append("None: Orchid connects through the bridges of the configuration.");
            else
                buf.append("None yet.");
            buf.append("</i></td></tr>\n");
        }
        for (GuardInfo gi : guards) {
            buf.append("<tr><td>");
            // with bridges, the guards are bridges
            renderRelay(buf, gi.getRelay(), false, _usesBridges);
            buf.append("</td><td>");
            if (gi.isPrimary())
                buf.append("<span title=\"Used first, in this order\">Primary</span>");
            else
                buf.append("Sampled");
            if (gi.isConfirmed()) {
                buf.append(", <span class=\"nowrap\" title=\"Used successfully");
                Date on = gi.getConfirmedOn();
                if (on != null)
                    buf.append(" since ").append(date(on));
                buf.append("\">confirmed</span>");
            }
            if (!gi.isListed())
                buf.append(", <span class=\"nowrap\" title=\"Not in the current consensus, so not used\">not listed</span>");
            buf.append("</td><td>");
            switch (gi.getReachability()) {
                case REACHABLE:
                    buf.append("Yes");
                    break;
                case UNREACHABLE:
                    buf.append("No");
                    break;
                default:
                    buf.append("<span title=\"Not tried since Orchid started\">Not tried</span>");
            }
            buf.append("</td><td>");
            Date sampled = gi.getSampledOn();
            buf.append(sampled != null ? date(sampled) : "&nbsp;");
            buf.append("</td></tr>\n");
        }
        buf.append("</table>\n");
    }

    /** "12.3 KiB", with a non-breaking space */
    private static String size(long bytes) {
        return DataHelper.formatSize2(bytes) + 'B';
    }

    /** "45s", "12m", "3h", "2d" */
    static String duration(long seconds) {
        if (seconds < 120)
            return seconds + "s";
        if (seconds < 120 * 60)
            return (seconds / 60) + "m";
        if (seconds < 48 * 60 * 60)
            return (seconds / (60 * 60)) + "h";
        return (seconds / (24 * 60 * 60)) + "d";
    }

    /** the date only, in UTC, as Tor writes it */
    private static String date(Date d) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(d);
    }

    /** "Germany" for "DE", in English, as the rest of the page */
    static String countryName(String cc) {
        String name = new Locale("", cc).getDisplayCountry(Locale.ENGLISH);
        return (name == null || name.isEmpty() || name.equalsIgnoreCase(cc)) ? cc : name;
    }

    /** the console's flag file name: "de", or a0 when unknown */
    static String flagCode(String cc) {
        if (cc == null || cc.length() != 2)
            return UNKNOWN_FLAG;
        String lc = cc.toLowerCase(Locale.US);
        return lc.replaceAll("[^a-z]", "").length() == 2 ? lc : UNKNOWN_FLAG;
    }
}
