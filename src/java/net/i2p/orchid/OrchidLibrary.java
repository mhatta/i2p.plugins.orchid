package net.i2p.orchid;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.util.Properties;

import com.subgraph.orchid.CircuitInfo;
import com.subgraph.orchid.Tor;
import com.subgraph.orchid.TorClient;

/**
 *  The Orchid that was actually loaded: its version, and whether it is
 *  one that this plugin can use.
 */
public class OrchidLibrary {
    private static final String VERSION_RESOURCE = "/com/subgraph/orchid/version.properties";

    private OrchidLibrary() {}

    /**
     *  Orchid's version.  Orchid 3.5.0 reads it from its jar through the
     *  JVM's cache of jar files, which may still hold the jar that an
     *  update of the plugin has replaced: read it here without the cache.
     */
    public static String getVersion() {
        URL url = TorClient.class.getResource(VERSION_RESOURCE);
        if (url != null) {
            try {
                URLConnection c = url.openConnection();
                c.setUseCaches(false);
                Properties p = new Properties();
                try (InputStream in = c.getInputStream()) {
                    p.load(in);
                }
                String v = p.getProperty("version");
                if (v != null && !v.trim().isEmpty())
                    return v.trim();
            } catch (IOException ioe) {
                // as Orchid says, then
            } catch (IllegalArgumentException iae) {
                // bad escape in the file
            }
        }
        return Tor.getFullVersion();
    }

    /**
     *  Looks for what the plugin needs of Orchid 3.5.0, by name, as an
     *  older Orchid would only fail later, with a NoSuchMethodError.
     *
     *  @return whether the loaded Orchid has it
     */
    public static boolean isUsable() {
        try {
            Class.forName("com.subgraph.orchid.IsolationLimitException", false, TorClient.class.getClassLoader());
            CircuitInfo.class.getMethod("isConflux");
            TorClient.class.getMethod("getClockSkew");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }
}
