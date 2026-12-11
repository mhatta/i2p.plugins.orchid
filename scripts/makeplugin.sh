#!/bin/sh
#
#  Package and sign a plugin as an su3 file.
#
#  usage: makeplugin.sh plugindir
#
#  The su3 signing key is kept in $PLUGIN_KEY_DIR (default ~/.i2p-plugin-keys),
#  under the name of the signer in plugindir/plugin.config:
#  mhatta_at_mail.i2p.ks (private, in a Java keystore) and
#  mhatta_at_mail.i2p.crt (the certificate routers need to verify the plugin).
#  If there is no key yet, one is made; keytool asks for the key
#  password twice.  The key password is read from standard input.
#
#  The keystore has a password of its own, "changeit" unless the key was
#  made with "SU3File keygen -p".  Give any other in $SU3_KEYSTORE_PASSWORD.
#  (SU3File takes it on its command line, where other local users can see
#  it while it signs.)
#
#  i2p.jar is taken from $I2PJAR, or from $I2P/lib, or ../i2p/pkg-temp/lib.
#
#  zzz 2010-02
#  zzz 2014-08 added support for su3 files
#  2026-12 su3 only: no more xpi2p, the format of the DSA-SHA1 keys
#

if [ -z "$I2PJAR" ]; then
	if [ -z "$I2P" -a -d "$PWD/../i2p/pkg-temp" ]; then
		I2P=$PWD/../i2p/pkg-temp
	fi
	I2PJAR=$I2P/lib/i2p.jar
fi

if [ ! -f "$I2PJAR" ]; then
	echo "Can't find i2p.jar. Set I2PJAR to its path, or I2P to the I2P installation directory."
	echo "On macOS with the default installation: export I2P=/Applications/i2p"
	exit 1
fi

CPATH=$I2PJAR
KEYDIR=${PLUGIN_KEY_DIR:-$HOME/.i2p-plugin-keys}
KEYTYPE=RSA_SHA512_4096

# put your files in here
PLUGINDIR=${1:-plugin}

PC=plugin.config
PCT=${PC}.tmp

if [ ! -d "$PLUGINDIR" ]
then
	echo "You must have a $PLUGINDIR directory"
	exit 1
fi

if [ ! -f "$PLUGINDIR/$PC" ]
then
	echo "You must have a $PLUGINDIR/$PC file"
	exit 1
fi

SIGNER=`grep '^signer=' "$PLUGINDIR/$PC" | cut -f 2 -d '='`
if [ -z "$SIGNER" ]
then
	echo "You must have a signer name in $PC"
	echo 'For example signer=you@example.org'
	exit 1
fi

# file names as routers look them up in certificates/plugin/
KEYNAME=`echo "$SIGNER" | sed s/@/_at_/`
PUBKEYSTORE=$KEYDIR/$KEYNAME.crt
PRIVKEYSTORE=$KEYDIR/$KEYNAME.ks

if [ ! -f "$PRIVKEYSTORE" -a ! -t 0 ]
then
	# keytool asks for a new password twice; ant gives it only once
	echo "There is no su3 signing key for $SIGNER yet. Make one first, from a terminal:"
	echo "  mkdir -p $KEYDIR && chmod 700 $KEYDIR"
	echo "  java -cp $CPATH net.i2p.crypto.SU3File keygen -t $KEYTYPE $PUBKEYSTORE $PRIVKEYSTORE $SIGNER"
	exit 1
fi

if [ ! -f "$PRIVKEYSTORE" ]
then
	echo "Creating new SU3 $KEYTYPE keys for $SIGNER"
	mkdir -p "$KEYDIR" || exit 1
	chmod 700 "$KEYDIR"
	java -cp "$CPATH" net.i2p.crypto.SU3File keygen -t $KEYTYPE "$PUBKEYSTORE" "$PRIVKEYSTORE" "$SIGNER" || exit 1
	echo '*** Save your password in a safe place!!! ***'
	rm -rf logs/
	chmod 444 "$PUBKEYSTORE"
	chmod 400 "$PRIVKEYSTORE"
	echo "Created new SU3 keys: $PUBKEYSTORE $PRIVKEYSTORE"
	echo "Routers need $PUBKEYSTORE as certificates/plugin/$KEYNAME.crt"
	echo "in their configuration directory to install the plugin."
fi

rm -f plugin.zip

OPWD=$PWD
cd "$PLUGINDIR"

grep -q '^name=' $PC
if [ "$?" -ne "0" ]
then
	echo "You must have a plugin name in $PC"
	echo 'For example name=foo'
	exit 1
fi

grep -q '^version=' $PC
if [ "$?" -ne "0" ]
then
	echo "You must have a version in $PC"
	echo 'For example version=0.1.2'
	exit 1
fi

# update the date
grep -v '^date=' $PC > $PCT
DATE=`date '+%s000'`
echo "date=$DATE" >> $PCT || exit 1
mv $PCT $PC || exit 1

# su3 plugins carry no key= line
grep -v '^key=' $PC > $PCT
mv $PCT $PC || exit 1

# zip it
zip -r "$OPWD/plugin.zip" * || exit 1

# get the version and use it for the su3 header
VERSION=`grep '^version=' $PC | cut -f 2 -d '='`
# get the name and use it for the file name
NAME=`grep '^name=' $PC | cut -f 2 -d '='`
SU3=${NAME}.su3
cd "$OPWD"

# sign it
echo 'Signing. ...'
if [ -n "$SU3_KEYSTORE_PASSWORD" ]
then
	java -cp "$CPATH" net.i2p.crypto.SU3File sign -c PLUGIN -t $KEYTYPE -p "$SU3_KEYSTORE_PASSWORD" plugin.zip "$SU3" "$PRIVKEYSTORE" "$VERSION" "$SIGNER" || exit 1
else
	java -cp "$CPATH" net.i2p.crypto.SU3File sign -c PLUGIN -t $KEYTYPE plugin.zip "$SU3" "$PRIVKEYSTORE" "$VERSION" "$SIGNER" || exit 1
fi
rm -f plugin.zip

# verify
echo 'Verifying. ...'
java -cp "$CPATH" net.i2p.crypto.SU3File showversion "$SU3" || exit 1
java -cp "$CPATH" net.i2p.crypto.SU3File verifysig -k "$PUBKEYSTORE" "$SU3" || exit 1
rm -rf logs/

echo 'Plugin file created: '
wc -c "$SU3"

exit 0
