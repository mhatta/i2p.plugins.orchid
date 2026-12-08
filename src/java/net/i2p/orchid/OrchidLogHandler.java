package net.i2p.orchid;

import com.subgraph.orchid.ApplicationProperties;
import com.subgraph.orchid.logging.LogHandler;
import com.subgraph.orchid.logging.Logger;
import com.subgraph.orchid.logging.SysLog;

import net.i2p.I2PAppContext;
import net.i2p.util.Log;
import net.i2p.util.LogManager;

/**
 *  Divert Orchid's log messages to the I2P router log.
 *
 *  Orchid has one handler for all its loggers.  It is static in Orchid's
 *  Logger class, so it is shared by everything that uses the copy of Orchid
 *  in this webapp's class loader, and nothing else.
 */
public class OrchidLogHandler implements LogHandler {

    private final LogManager _mgr;

    public OrchidLogHandler(I2PAppContext ctx) {
        _mgr = ctx.logManager();
        // Orchid drops debug messages before they reach a handler
        // unless its threshold is lowered
        if (_mgr.getLog("com.subgraph.orchid").shouldDebug())
            ApplicationProperties.setLoggingThreshold(SysLog.DEBUG);
        Logger.setHandler(this);
    }

    /**
     *  Give Orchid's default handler (standard error) back to Orchid,
     *  if this is still the handler.
     */
    public void close() {
        if (Logger.getHandler() == this)
            Logger.setHandler(null);
    }

    /**
     *  @param name the simple name of the class that logged the message
     */
    public void log(SysLog level, String name, String message, Throwable throwable) {
        Log log = _mgr.getLog("com.subgraph.orchid." + name);
        int i2pLevel = toI2PLevel(level);
        if (log.shouldLog(i2pLevel))
            log.log(i2pLevel, "[Orchid] " + message, throwable);
    }

    private static int toI2PLevel(SysLog level) {
        if (level.isGreaterOrEqual(SysLog.ERROR))
            return Log.ERROR;
        if (level.isGreaterOrEqual(SysLog.WARNING))
            return Log.WARN;
        if (level.isGreaterOrEqual(SysLog.INFORMATIONAL))
            return Log.INFO;
        return Log.DEBUG;
    }
}
