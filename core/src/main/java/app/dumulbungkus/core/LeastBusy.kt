package app.dumulbungkus.core

/**
 * v0.36.120: jalur dengan paling sedikit item (aktif + menunggu) di antara [lanes]; seri dimenangkan yang lebih depan.
 * Murni (tanpa Android) supaya mudah diuji; `DirectLanePick.pick` (download) mengisinya dari antrean.
 */
fun leastBusyLane(lanes: List<String>, activeIds: Set<String>, queuedIds: List<String>): String? =
    lanes.minByOrNull { id -> (if (id in activeIds) 1 else 0) + queuedIds.count { it == id } }
