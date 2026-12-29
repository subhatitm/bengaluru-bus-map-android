package city.bengaluru.mapviewer

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Repository for crowdsourced bus pings.
 *
 * publishBusPing uploads a single ping. fetchActiveBuses returns pings updated within the last
 * 5 minutes (stale pings are filtered out).
 */
interface CrowdsourceBusRepository {
    fun publishBusPing(ping: BusPing)
    fun fetchActiveBuses(now: Long = System.currentTimeMillis()): List<BusPing>
    val isConfigured: Boolean
}

/**
 * No-op repository used when the backend is not configured (CROWD_BACKEND_URL not set).
 * Disables live sync with a clear setup banner.
 */
object UnconfiguredCrowdsourceBusRepository : CrowdsourceBusRepository {
    override fun publishBusPing(ping: BusPing) {
        // No-op: backend not configured.
    }

    override fun fetchActiveBuses(now: Long): List<BusPing> =
        emptyList()

    override val isConfigured: Boolean = false
}

/**
 * In-memory repository for testing. Stores pings in a thread-safe list.
 */
class InMemoryCrowdsourceBusRepository : CrowdsourceBusRepository {
    private val pings = CopyOnWriteArrayList<BusPing>()

    override fun publishBusPing(ping: BusPing) {
        pings.add(ping)
    }

    override fun fetchActiveBuses(now: Long): List<BusPing> {
        return pings.filter { !it.isStale(now) }.toList()
    }

    override val isConfigured: Boolean = true

    fun clear() { pings.clear() }
}
