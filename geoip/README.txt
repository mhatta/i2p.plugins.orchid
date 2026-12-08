The plugin ships Tor's geoip database (IPv4 address ranges to country
codes) as geoip/geoip.gz.  Orchid uses it for the {cc} entries of
EntryNodes, ExitNodes, ExcludeNodes and ExcludeExitNodes, and for the
country codes of relays.

The build takes it from the file named by the property geoip.file,
by default /usr/share/tor/geoip (on Debian and Ubuntu: apt install
tor-geoipdb), or from tools/update-geoip.sh of Orchid.  Without it the
plugin is built without a database, and every relay has the country
code "??".

Tor makes the file from the IPFire Location database
(https://location.ipfire.org/), which is licensed under the Creative
Commons Attribution-ShareAlike 4.0 International license (CC BY-SA 4.0):
https://creativecommons.org/licenses/by-sa/4.0/
