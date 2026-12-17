package space.ajcool.ardapaths.core.backup.progress;

/**
 * Kind of long-running marker operation represented by an active job.
 */
public enum OperationKind {
    /**
     * Exporting current ArdaPaths data to disk.
     */
    BACKUP,

    /**
     * Importing ArdaPaths data from disk into the server.
     */
    RESTORE,

    /**
     * Counting markers by stored calendar (Shire Reckoning vs legacy Gregorian time).
     */
    TIME_AUDIT,

    /**
     * Adding Shire Reckoning times to markers that only have a legacy Gregorian time.
     */
    TIME_UPDATE
}
