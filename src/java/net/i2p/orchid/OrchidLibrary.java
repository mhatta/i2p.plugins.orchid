package net.i2p.orchid;

import com.subgraph.orchid.CircuitInfo;
import com.subgraph.orchid.TorClient;

/**
 *  The Orchid that was actually loaded: whether it is one that this
 *  plugin can use.
 */
public class OrchidLibrary {
    private OrchidLibrary() {}

    /**
     *  Looks for what the plugin needs of Orchid (since 3.5.0), by name, as an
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
