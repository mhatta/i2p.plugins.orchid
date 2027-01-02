# Changes

Versions are the version of Orchid, then the revision of the plugin for it.

## 3.6.1-1 — 2027-0-02

- Use Orchid 3.6.1:
  - a destination that three exits cannot reach fails at once; before, Orchid tried again for two minutes
  - with `ExitNodes`, a request to a port that no allowed exit serves no longer stops every other connection for an hour
  - an exit or an onion service can no longer cut off all other connections, or fill the memory, with malformed or tiny cells
  - circuits go on being built after an error; before, one such error, as with a consensus without bandwidth weights, ended it until the restart
  - Orchid works with a consensus that expired within a day, as when the clock is a few hours ahead
  - a bridge that was away at the start is asked again
  - the entry guards are no longer lost when the router is killed while they are saved
- orchid-pow stays at 3.5.0: it has not changed
- A host name with two dots at its end, `example.i2p..`, no longer passes the check that keeps I2P names from Tor
- `orchid.config`:
  - a line that is not `name=value`, such as `ExitNodes {de}` as in a torrc, is reported; before, it was ignored without a word
  - a bridge line written as in a torrc is no longer repeated in the router log and on the plugin's page
  - several `bridge=` lines all count; before, only the last one did
  - an option given twice is reported; the last one counts
  - Orchid is not started, and the page says why, when the file cannot be read, when `useBridges` is not 0 or 1, and when it is 1 without a bridge that can be used. Before, it connected without bridges, or waited without end
- An error while Orchid starts, as with a class that cannot be loaded, is shown on the page instead of *Starting...*

## 3.6.0-1 — 2026-12-28

- Use Orchid 3.6.0:
  - `ExitNodes`, `EntryNodes`, `ExcludeNodes` and `ExcludeExitNodes` in `orchid.config` work; up to 3.5.0 they had no effect. `ExcludeNodes` applies to middle relays too
  - an entry of these lists that cannot be read keeps Orchid from starting, instead of being left out silently
  - onion services with a subdomain (`www.example.onion`) can be reached
  - at the limit of isolation groups to an onion service, the circuit idle for longest makes room; before, the service could not be reached until its circuits were too old
  - time limits for whole handshakes and directory answers, so that a relay or bridge that sends a byte now and then does not hold Orchid up
- orchid-pow stays at 3.5.0: it has not changed
- Console: when Orchid does not start, the page says why

## 3.5.0-1 — not released

Its changes are in 3.6.0-1.

- Signed by `orchid@mail.i2p`, a key used for Orchid only, instead of `mhatta@mail.i2p`. Put `orchid_at_mail.i2p.crt` in `certificates/plugin/`, remove the old plugin, then install this one.
- Updates from the router: `updateURL.su3` is `http://uogr2wgmxd6ds5bdbrefyrcigh2kcrg673hhrvneo472syb5gfta.b32.i2p/orchid/orchid.su3`
- One `orchid.su3` for new installs and updates alike, in place of `orchid.su3` and `orchid-update.su3`: it ships `orchid.config.default`, which the plugin copies to `orchid.config` when there is none, so that an update leaves the configuration as it is
- Use Orchid 3.5.0:
  - conflux: exit streams over two linked circuits to the same exit, when the consensus says so
  - IPv6 to the first hop (`ClientUseIPv6`, `ClientPreferIPv6ORPort`)
  - one rule for internal addresses: destinations of streams, answers of exits and IPv6 ORPorts of relays
  - fixes for hangs and stuck streams when circuits close or exits end streams
- Ship orchid-pow 3.5.0 (LGPL-3.0, from Maven Central, checked against its SHA-256), so that onion services that ask for proof of work can be reached
- Console: circuits whose streams go over a conflux set say so, with the other legs of the set below them; a warning when the computer's clock is more than an hour from the relays'
- `PluginIsolationFallback=0` in `orchid.config` refuses a connection at the limit of isolation groups instead of using the shared circuits; the console counts the connections that used them
- Console: no inline JavaScript; the page is sent with a `Content-Security-Policy` header that allows scripts from the plugin's files only, no plugins, no forms and no framing by other sites
- Console: the version of Orchid is right after an update without a router restart, where the old one was shown
- Orchid is not started, and the console and the log say why, if the router loaded an Orchid too old for the plugin
- Console: the traffic with relays, which includes Orchid's own, is shown beside that of the outproxy, which stays at 0 until it is used
- The isolation limit is recognised by Orchid's `IsolationLimitException`, no longer by the text of the message
- `orchid.config`: the options of Orchid 3.5.0 (proof of work, conflux, IPv4 and IPv6)

## 3.3.0-1 — 2026-12-11

- Use Orchid 3.3.0:
  - obfs4 bridges, in pure Java, with no pluggable transport program
  - unreachable bridges are tried again with a backoff
  - internal addresses in an exit's answer to a name lookup are dropped
  - Orchid stops quietly, and releases everything when it fails to start
- Console: the destinations of streams are hidden while `safeLogging` is on (the default), until **Show** is clicked; the page is sent with `Cache-Control: no-store`, `Referrer-Policy: no-referrer` and `X-Content-Type-Options: nosniff`
- Console: entry guards, and the first relay of each circuit, are no longer linked to Relay Search, which would tell metrics.torproject.org which guards the router uses; their fingerprints are in the tooltip
- Console: bridges in the Circuit Monitor are shown without their address, port or fingerprint, as the bridge lines in the configuration
- Console: a warning while Orchid is not the registered outproxy, as I2PTunnel then uses the tunnel's I2P outproxies instead; the README says how to use Tor only
- `orchid.config`: a `#` in a value, as in some bridge lines, is kept instead of cutting the line short; comments only at the start of a line
- Build: `ant plugin` also writes the signer's certificate and `SHA256SUMS`, and prints the certificate's fingerprint; the README says how to check it before installing
- An earlier instance of the plugin still registered as the outproxy, as one left behind by an update, is stopped and replaced; while another outproxy plugin is registered, Orchid tries again every minute
- Orchid is no longer left registered when the plugin is stopped while it bootstraps, nor started after the webapp is stopped; if another outproxy plugin is registered, the error is logged and the console says so instead of "Yes"
- The console page answers GET only; drop the Jetty-derived `BasicServlet` (Apache-2.0), which the page no longer needed, and the stale `scripts/runtor`

## 3.2.0-1 — 2026-12

- Maintained at <https://github.com/mhatta/i2p.plugins.orchid>; signed by mhatta@mail.i2p. Remove the old plugin before installing.
- Use Orchid 3.2.0, unmodified, in place of the fork of Orchid 1.2.2: v3 onion services, ntor-v3, congestion control, WebTunnel bridges, current directory authorities and protocols
- `orchid.config`: option names of Orchid 3.x (Tor's names); unknown options are logged and skipped
- Tor's geoip database (IPFire Location) in place of MaxMind `GeoIP.dat`
- Outproxy sockets honor socket timeouts
- Requires I2P 2.11.0 and Java 17
- su3 only; no more pack200 or xpi2p
- Outproxy streams to different hosts use different circuits (`IsolateDestAddr`, on by default); `.i2p` names are never sent to Tor; internal addresses are refused by Orchid; destinations are no longer logged at INFO
- Console: Orchid's options with their descriptions and defaults, bridge lines hidden, skipped options listed, shown also while stopped
- Fix an exception on the console page before the plugin has started
- Build against an I2P installation (`i2p.install`) or an i2p.i2p tree; `ant prepare` builds without signing
- Status page rewritten for Orchid 3.2: bootstrap and traffic; circuits with their purpose, state, isolation and relays (flag, nickname linked to Relay Search, version, bandwidth and flags on hover); the streams of each circuit with their destination, traffic and age; the entry guards with their role, reachability and sampling date

## 1.2.2-0.6 — 2019-08-21

- Overhaul front-end to use full html output and a default light theme
- Enable GeoIP lookups for nodes to permit display of flags
- Add country code lookups for nodes and display on tooltip
- Mitigate logging output issues caused by html output
- Set `useMicroDescriptors` to FALSE so additional node information can be presented in the UI, if enough memory available
- Allow 2nd parameter in extra-info-digest when pulling full descriptors
- Display platform, observed bandwidth and uptime on circuit node tooltips
- Add hints and notes to config section, and include missing options
- Change `maxCircuitDirtiness` to Tor default of 10 minutes
- Update dizum dirauth IP

## 1.2.2-0.5 — 2019-06-24

- Remove unused XMLRPC Transport and related libs
- Reduce max descriptor age
- Enforce max certificates file age

## 1.2.2-0.4 — 2019-01-16

- Remove restrictive SSL cipher list which caused nothing to work (ticket #2079)

## 1.2.2-0.3 — 2018-04-15

- Reduce max consensus age again (ticket #1220)
- Don't load a cached-microdesc from disk that is too old (ticket #1937)
- Update dirauths (ticket #2079)
- Fix spurious errors at shutdown (ticket #2079)
- Fix for new certificate types in tor-spec 4.2 (ticket #2079)

## 1.2.2-0.2 — 2016-08-14

- Add `Stream.isClosed()`
- Implement more methods in `TorStreamSocket`
- Escape HTML on status page
- Fix HTML error on status page

## 1.2.2-0.1 — 2016-08-05

- Don't load a consensus from disk that is too old (ticket #1220, orchid issue #24, bitcoinj issue #1064)
- Fix reopening HS circuit after close (ticket #1251)
- Delay registration until initialization complete
- `HTTPConnection.getHost()` fix

## 1.2.1-0.1 (unreleased) — 2016-08-03

- Merge of bitcoinj changes, including deadlock fixes (ticket #1207), NPE fix (ticket #1221), and configuration rewrite
- `ConfigNodeFilter.createIdentityFilter()` fix

## 1.0.0-0.5 — 2016-07-30

- Update hardcoded dirauths
- Add su3 plugin build support

## 1.0.0-0.4 — 2014-03-01

- Catch policy exception to correctly set failed state (ticket #1201)
- Hopefully fix deadlock (ticket #1207)

## 1.0.0-0.3 — 2014-01-10

- Better logging of startup errors
- Add config file support
- Add circuit status to servlet

## 1.0.0-0.2 — 2014-01-08

- Change from jsp to java servlet
- Start controller from servlet, not `clients.config`, to avoid class loader issues
- Fix `webapps.config` location
- Fix console link
- Fix classpath issues
- Add status info using `TorConfig`

## 1.0.0-0.1 — 2014-01-04

- Initial checkin
