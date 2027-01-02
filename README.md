# Orchid outproxy plugin for I2P

[![Release](https://img.shields.io/github/v/release/mhatta/i2p.plugins.orchid?sort=semver)](https://github.com/mhatta/i2p.plugins.orchid/releases)
[![Orchid](https://img.shields.io/badge/Orchid-3.6.1-7b5ea7)](https://github.com/mhatta/Orchid/releases/tag/v3.6.1)
[![I2P](https://img.shields.io/badge/I2P-2.11.0%2B-2c4a7e)](https://i2p.net/)
[![Java](https://img.shields.io/badge/Java-17%2B-e76f00)](https://openjdk.org/)
[![License: BSD-3-Clause](https://img.shields.io/badge/license-BSD--3--Clause-blue)](LICENSE.txt)

This I2P router plugin bundles [Orchid](https://github.com/mhatta/Orchid),
a Tor client written in Java, and registers it with the router as an
outproxy. The client tunnels of I2PTunnel (HTTP proxy, CONNECT proxy and
SOCKS) can then reach the clearnet, and Tor onion services, through Tor,
without a separate `tor` process and without I2P's own outproxies.

The plugin was written by zzz in 2014 around a fork of Orchid 1.2.2.
Since 3.2.0-1 it is maintained here and uses current Orchid releases
unmodified.

## Features

- **Tor in the router:** a Tor client in pure Java, run by the router; no
  `tor` binary, no SOCKS port to set up.
- **Used by I2PTunnel:** HTTP, CONNECT, SOCKS4a and SOCKS5 client
  tunnels send clearnet hosts to the plugin when "Use Outproxy Plugin"
  is on (the default).
- **Current Tor:** v3 onion services, ntor-v3, congestion control,
  conflux, IPv6 to the first hop, current directory authorities and
  protocols (see
  [Orchid](https://github.com/mhatta/Orchid) for the details).
- **One host, one circuit:** each destination host gets circuits of its
  own (`IsolateDestAddr`, on by default), since I2PTunnel cannot isolate
  its clients by credentials as Tor Browser does.
- **Nothing leaks to the exit that should not:** `.i2p` names are never
  sent to Tor; internal addresses (localhost, private and link-local
  addresses, in any form) are refused; host names are resolved by the
  exit, never locally.
- **Bridges:** plain bridges, and the obfs4 and webtunnel transports,
  built in: no pluggable transport program is needed.
- **Onion services under attack:** the proof of work they may ask for
  (Equi-X) is solved, with [orchid-pow](https://github.com/mhatta/Orchid/tree/v3.5.0/pow).
- **Console page:** bootstrap and traffic, circuits with their relays and
  streams, entry guards, and the configuration with the options Orchid
  skipped.

## Requirements

- I2P 2.11.0 or later
- Java 17 or later (as I2P 2.11.0 itself requires)

## Installing

The plugin is signed by `orchid@mail.i2p`, whose su3 certificate does
not come with I2P. A router refuses to install an su3 plugin from a
signer it does not know, so first:

1. Download the certificate `orchid_at_mail.i2p.crt` from the
   [latest release](https://github.com/mhatta/i2p.plugins.orchid/releases/latest).
2. Check its fingerprint. Whoever could replace the plugin on GitHub
   could replace the certificate too, so compare it with the fingerprint
   published apart from GitHub: in the OpenPGP-signed git tag of the
   release (`git tag -v <tag>`) and on <https://www.mhatta.org/>.

   ```sh
   keytool -printcert -file orchid_at_mail.i2p.crt | grep SHA256:
   # or
   openssl x509 -in orchid_at_mail.i2p.crt -noout -fingerprint -sha256
   ```

3. Put it in `certificates/plugin/` under the router's configuration
   directory, creating the directories if they are missing:

   | System | Configuration directory |
   |---|---|
   | Linux | `~/.i2p` |
   | Linux, as a service (Debian/Ubuntu package) | `/var/lib/i2p/i2p-config` |
   | Windows | `%LOCALAPPDATA%\I2P` (`%APPDATA%\I2P` for older installs) |
   | macOS | `~/Library/Application Support/i2p` |

4. Install `orchid.su3` in the router console under
   **Config → Plugins → Plugin Installation** (from its URL or from
   the file).

### Upgrading from 3.3.0-1 or earlier

From 3.6.0-1 the plugin is signed by `orchid@mail.i2p`, a key of its own,
instead of `mhatta@mail.i2p`. A router refuses to update a plugin to one
signed by someone else, so put `orchid_at_mail.i2p.crt` in place as
above, remove the old plugin (**Config → Plugins → Delete**), then
install this one. Removing the plugin also removes `orchid.config`: keep
a copy if you changed it, and put it back after installing.

The router goes on trusting `mhatta_at_mail.i2p.crt` for any plugin it
is given: delete it from `certificates/plugin/` unless another plugin
you use is signed by `mhatta@mail.i2p`.

### Upgrading from 1.2.2-0.6 or earlier

Versions up to 1.2.2-0.6 were signed by `zzz-plugin@mail.i2p`. A router
refuses to update a plugin to one signed by someone else, so remove the
old plugin first (**Config → Plugins → Delete**), then install this one.

Removing the plugin also removes its configuration, `orchid.config`:
keep a copy if you changed it. The option names changed with Orchid
3.x; carry your settings over by hand (see [Configuration](#configuration)).

## Using

After installing, the plugin starts Orchid and registers it as the
router's outproxy once Orchid has bootstrapped (this takes a minute or
so the first time). The console gets a link, **Orchid**, to its page,
`/orchid/`.

The plugin is then used by every HTTP, CONNECT and SOCKS client tunnel
that has **Use Outproxy Plugin** checked in the Hidden Services Manager
(the default), for every host that is not an I2P one. It takes
precedence over the outproxies listed for the tunnel, but only while it
is registered.

### Using Tor only

While Orchid is not registered (while it bootstraps, after it is
stopped, or if it fails to start), I2PTunnel does not wait for it: it
quietly sends clearnet requests to the outproxies listed for the
tunnel, which are I2P outproxies run by volunteers, not Tor. The stock
HTTP proxy lists one. The plugin's page warns while this is so.

To use Tor and nothing else, edit each client tunnel that uses the
plugin in the **Hidden Services Manager** (`/i2ptunnelmgr`), empty
**Outproxies** and **SSL Outproxies**, and save. Clearnet requests then
fail with an error page while Orchid is not registered, instead of
going elsewhere.

### Checking that it works

1. On the plugin's page, `/orchid/`, **Status** should be *Running*,
   **Registered with I2P** *Yes*, and **Bootstrap** 100%. *In progress...*
   means Orchid has not finished bootstrapping yet.
2. Ask Tor's check service through the I2P HTTP proxy (usually
   `127.0.0.1:4444`):

   ```sh
   curl -x http://127.0.0.1:4444 https://check.torproject.org/api/ip
   ```

   `"IsTor":true` means the request left through a Tor exit, so through
   the plugin. `"IsTor":false` means it went out some other way, such
   as one of I2P's outproxies. In a browser set to use the proxy,
   <https://check.torproject.org/> says the same.
3. While the request runs, its stream appears under an exit circuit in
   the plugin's **Circuit Monitor**. Its target is hidden; click
   **Show** next to *Destinations hidden* to see
   `check.torproject.org:443`.

## Configuration

The configuration is `plugins/orchid/orchid.config` in the router's
configuration directory. It is read when the plugin starts: after a
change, stop and start the plugin under **Config → Plugins**. The plugin
creates it on first start, from the commented default
`orchid.config.default` beside it; updates leave it as it is.

- Option names are Tor's (see the
  [tor manual](https://gitlab.torproject.org/tpo/core/tor/-/blob/main/doc/man/tor.1.txt)),
  without regard to case.
- Values are written as in a `torrc`: booleans as `1` or `0`, intervals
  as a number and a unit (`10 minutes`), lists separated by commas, and
  `auto` where Tor accepts it.
- One option per line, as `name=value`. Of an option given twice the
  last one counts, except for `bridge`.
- Unknown, obsolete or bad options are skipped; they are listed in the
  router log and on the plugin's page.
- Some mistakes keep Orchid from starting, so that a slip does not
  connect you to Tor without your bridges, or through relays that you
  meant to avoid; the plugin's page says what is wrong. These are an
  `orchid.config` that cannot be read, a bad `useBridges`, `useBridges=1`
  without a bridge that can be used, and an entry of `exitNodes`,
  `entryNodes`, `excludeNodes` or `excludeExitNodes` that cannot be read.
  These lists work since 3.6.0-1: with earlier versions they had no
  effect, so check them when you update.
- A line is a comment only if it starts with `#`. A `#` after a value
  is part of the value (bridge lines may hold one), so do not put
  comments at the end of a line.

The file installed with the plugin lists the usual options, commented
out. The plugin's page shows all of them, with their current values and
defaults. Some examples:

```properties
# exits in Germany or the Netherlands only
exitNodes={de},{nl}
strictNodes=1

# share circuits between hosts (each host gets its own by default)
isolateDestAddr=0
```

### Bridges

Where Tor is blocked, set `useBridges=1` and give one bridge line per
property, as `bridge`, `bridge.1`, `bridge.2`, and so on, or all as
`bridge`. Messages about them count them from `bridge.1`. Bridge lines
can be had from <https://bridges.torproject.org/>.

```properties
useBridges=1
bridge=obfs4 192.0.2.3:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=... iat-mode=0
bridge.1=webtunnel 192.0.2.2:443 0123456789ABCDEF0123456789ABCDEF01234568 url=https://example.com/path
```

The plugin's page counts the bridge lines but does not show them.

## Privacy notes

- **Isolation:** each destination host gets circuits of its own. When
  more than 64 hosts have streams open at once (a page that loads from
  many hosts), the streams beyond that share circuits rather than fail,
  unless `PluginIsolationFallback=0` is set in `orchid.config`; the
  plugin's page counts how many did.
- **Not a browser:** Tor Browser also hides much of what a browser gives
  away (fingerprint, cookies, cache) and isolates by first-party site.
  The plugin only carries the traffic: use a browser profile meant for
  it.
- **Logs and console:** destinations are logged only at DEBUG, and as
  `[scrubbed]` while `safeLogging` is on (the default). The router
  console has no password by default, so other users of the same
  computer can open it: while `safeLogging` is on, the plugin's page
  hides the destinations of open streams until you click **Show**, and
  is sent with `Cache-Control: no-store`, so that browsers do not keep
  it. Set `safeLogging=0` to show and log them always. **Show** is
  open to anyone who can open the console: on a computer with other
  users, set a console password (**Config → UI → Router Console
  Password**). Bridge addresses are not shown on the page.
- **Relay Search links:** the nicknames of middle and exit relays on the
  plugin's page link to Relay Search on metrics.torproject.org, which
  opens in your usual browser, not through Tor. Entry guards, and the
  first relay of each circuit, are not linked, since that would tell the
  site which guards this computer uses; their fingerprints are in the
  tooltip.
- **Plain HTTP stands out:** for `http://` URLs, I2P's HTTP proxy
  rewrites the request and drops some headers (the `Accept` ones among
  them), so requests look unlike any common browser, whatever the
  `User-Agent`. HTTPS goes through unchanged: prefer it.
- **Orchid is not tor:** the TLS of Orchid's connections to relays
  differs from that of the C `tor`, so the guard, or anyone watching the
  network, may tell that Orchid is used. Where using Tor at all must not
  be seen, use obfs4 or webtunnel [bridges](#bridges).
- **Local only:** the outproxy is reachable only through the router's
  own client tunnels.
- **Proof of work costs CPU:** an onion service under attack may ask for
  a puzzle before it answers, and the router's computer solves it, up
  to `onionServicePowMaxEffort` (10000, as Tor). A page that loads many
  such services can keep a core busy for a while; set the option lower,
  or to 0 to never solve one.

## Troubleshooting

- **Install failed: "unknown signer: orchid@mail.i2p"**: the router
  has no certificate for the signer. Put `orchid_at_mail.i2p.crt` in
  `certificates/plugin/` under the router's configuration directory
  (see [Installing](#installing)).
- **Install failed: "bad signature"**: the router has a certificate
  named `orchid_at_mail.i2p.crt`, but not the one for the key that
  signed the plugin. Most often it is an old copy in the installation
  directory, such as `/usr/share/i2p/certificates/plugin/` for the
  Debian/Ubuntu package, which the router reads *before* the
  configuration directory. Remove it, keep only the current certificate
  in the configuration directory, and install again. To check a
  certificate against the plugin file:

  ```sh
  java -cp /path/to/i2p/lib/i2p.jar net.i2p.crypto.SU3File verifysig \
      -k orchid_at_mail.i2p.crt orchid.su3
  ```

- Orchid's messages are in the router log (**Logs** in the console),
  tagged `[Orchid]`. For more detail, set `com.subgraph.orchid` to
  `DEBUG` under **Config → Logging**, then stop and start the plugin.
- If the plugin's page shows the bootstrap stuck below 100%, Tor is
  probably blocked where the router runs: try [bridges](#bridges).
- Options that Orchid did not accept are listed at the top of the
  configuration on the plugin's page.

## Building

You need Ant, Java 17 or later, `zip`, and the jars of I2P 2.11.0 or
later, `i2p.jar` and `javax.servlet.jar`. Take them from an I2P
installation, whose `lib/` holds both:

```sh
ant -Di2p.install=/path/to/i2p
```

or from an i2p.i2p source tree, by default `../i2p.i2p`, built far
enough for `build/i2p.jar` and `apps/jetty/jettylib/javax.servlet.jar`:

```sh
ant -Di2pbase=/path/to/i2p.i2p
```

The build downloads the Orchid release jar from GitHub, and the
orchid-pow jar from Maven Central, and checks their SHA-256 checksums. It also takes Tor's geoip database from
`/usr/share/tor/geoip` (`apt install tor-geoipdb`), or the file named by
`geoip.file`; see [geoip/README.txt](geoip/README.txt).

| Target | Result |
|---|---|
| `ant prepare` | the plugin directory, `plugin/`, unsigned |
| `ant` or `ant plugin` | also `orchid.su3`, signed, for new installs and updates alike |
| `ant clean` | removes what the build made |

### Signing

The su3 files are signed with the key of the signer in
`scripts/plugin.config`, kept in `~/.i2p-plugin-keys` (or
`$PLUGIN_KEY_DIR`) as `<signer>.ks`, with `@` written as `_at_`. Make the
key once, from a terminal (it asks for the password of the new key):

```sh
mkdir -p ~/.i2p-plugin-keys && chmod 700 ~/.i2p-plugin-keys
java -cp /path/to/i2p.jar net.i2p.crypto.SU3File keygen -t RSA_SHA512_4096 \
    ~/.i2p-plugin-keys/orchid_at_mail.i2p.crt \
    ~/.i2p-plugin-keys/orchid_at_mail.i2p.ks orchid@mail.i2p
```

The keystore has a password of its own: `changeit`, unless the key was
made with `keygen -p <password>`. `ant` asks for both passwords; leave the
keystore password empty if it is the default. (`SU3File` takes the
keystore password on its command line, where other local users can see
it while it signs.)

`ant plugin` also puts the certificate, `orchid_at_mail.i2p.crt`, and
`SHA256SUMS` of the su3 files and the certificate next to the su3 files,
and prints the certificate's fingerprint. Publish all four with each
release; routers need the certificate to install the plugin. Publish
the fingerprint apart from GitHub as well (in the signed tag and on the
website), so that users can check the certificate. Keep the `.ks` and its password safe: a lost key means that
users have to remove the plugin and install it again.

To move to a newer Orchid, set `orchid.version` and `orchid.sha256`
(from the release's `SHA256SUMS`) in `build.xml`.

## History

- 2014: written by zzz around a fork of Orchid 1.2.2, maintained in the
  I2P project's repositories.
- 2019: front end reworked (1.2.2-0.6), the last version from there.
- 2026: maintained here, on current Orchid releases.

See [CHANGES.md](CHANGES.md) for every version.

## License

The plugin is under the 3-clause BSD license, as I2P; see
[LICENSE.txt](LICENSE.txt). Orchid is under the 3-clause BSD license as
well; the plugin ships its license as `licenses/LICENSE-Orchid.txt`.
orchid-pow, the proof-of-work solver, is under the LGPL 3.0, as
tevador's Equi-X it is ported from; it is shipped unmodified as its own
jar, `lib/orchid-pow.jar`, which may be replaced, with its licenses in
`licenses/` and its source in the
[Orchid repository](https://github.com/mhatta/Orchid/tree/v3.5.0/pow).
Tor's geoip database, made from the IPFire Location database, is under
CC BY-SA 4.0; see [geoip/README.txt](geoip/README.txt).
