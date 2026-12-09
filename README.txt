Orchid outproxy plugin for I2P

This plugin bundles Orchid, a Tor client written in Java
(https://github.com/mhatta/Orchid), and registers it with the router as
an outproxy.  The HTTP and CONNECT client tunnels of I2PTunnel can then
reach the clearnet through Tor, with "Use Outproxy Plugin" enabled
(the default).

The plugin was written by zzz in 2014 around a fork of Orchid 1.2.2.
Since 3.2.0-1 it is maintained at
https://github.com/mhatta/i2p.plugins.orchid and uses current Orchid
releases unmodified.

Requirements: I2P 2.11.0 or later, Java 17 or later.


Installing
----------

The plugin is signed by mhatta@mhatta.org, whose su3 certificate does
not come with I2P.  Before installing, put the certificate
mhatta_at_mhatta.org.crt in the directory certificates/plugin/ of the
router's configuration directory (~/.i2p on Linux, %APPDATA%\I2P on
Windows; create the directories if they are missing).

Versions before 3.2.0-1 were signed by zzz-plugin@mail.i2p.  A router
refuses to update a plugin to one signed by someone else, so remove the
old plugin first (Config > Plugins > Delete), then install this one.
Removing the plugin also removes its configuration, orchid.config:
keep a copy if you changed it.  The option names changed with Orchid
3.x; see orchid.config.


Building
--------

You need Ant, Java 17 or later, zip, and the jars of I2P 2.11.0 or later:
i2p.jar and javax.servlet.jar.  Take them from an I2P installation,

  ant -Di2p.install=/path/to/i2p

whose lib/ holds both, or from an i2p.i2p source tree, by default
../i2p.i2p, built far enough for build/i2p.jar and
apps/jetty/jettylib/javax.servlet.jar:

  ant -Di2pbase=/path/to/i2p.i2p

The build downloads the Orchid release jar from GitHub and checks its
SHA-256 checksum.  It also takes Tor's geoip database from
/usr/share/tor/geoip (apt install tor-geoipdb), or the file named by
geoip.file; see geoip/README.txt.

"ant prepare" stops at the plugin directory, plugin/, without signing.
"ant" (or "ant plugin") also makes orchid.su3 for new installs and
orchid-update.su3 for updates, signed with the su3 key of the signer in
scripts/plugin.config, kept in ~/.i2p-plugin-keys (or $PLUGIN_KEY_DIR);
scripts/makeplugin.sh says how to make one if there is none.
