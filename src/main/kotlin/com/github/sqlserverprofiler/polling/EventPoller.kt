package com.github.sqlserverprofiler.polling

import com.github.sqlserverprofiler.models.ProfilerEvent
import com.intellij.database.remote.jdbc.RemoteConnection
import com.intellij.openapi.diagnostic.Logger
import org.w3c.dom.Element
import java.io.StringReader
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Polls SQL Server for Extended Events from the ring buffer
 */
class EventPoller(
    private val remoteConnection: RemoteConnection,
    private val sessionName: String,
    private val isAzureSQL: Boolean,
    private val onEventsReceived: (List<ProfilerEvent>) -> Unit
) {
    companion object {
        private val LOG = Logger.getInstance(EventPoller::class.java)
    }

    private var executor: ScheduledExecutorService? = null
    private var isPolling = false

    /**
     * Start polling for events
     */
    fun start(intervalSeconds: Long = 2) {
        if (isPolling) {
            LOG.warn("Polling is already running")
            return
        }

        isPolling = true
        executor = Executors.newSingleThreadScheduledExecutor()

        executor?.scheduleAtFixedRate({
            try {
                pollEvents()
            } catch (e: Exception) {
                LOG.error("Error polling events", e)
            }
        }, 0, intervalSeconds, TimeUnit.SECONDS)

        LOG.info("Started polling for session: $sessionName")
    }

    /**
     * Stop polling
     */
    fun stop() {
        isPolling = false
        executor?.shutdown()
        try {
            executor?.awaitTermination(5, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            LOG.warn("Interrupted while waiting for executor to terminate")
        }
        executor = null
        LOG.info("Stopped polling for session: $sessionName")
    }

    /**
     * Poll for new events from the ring buffer
     */
    private fun pollEvents() {
        if (!isPolling) return

        val dmv = if (isAzureSQL) "sys.dm_xe_database_sessions" else "sys.dm_xe_sessions"

        val sql = """
            SELECT CAST(target_data AS XML) AS EventData
            FROM sys.dm_xe_session_targets AS t
            INNER JOIN $dmv AS s
                ON t.event_session_address = s.address
            WHERE s.name = ?
                AND t.target_name = 'ring_buffer'
        """.trimIndent()

        try {
            val stmt = remoteConnection.prepareStatement(sql)
            stmt.setString(1, sessionName)
            val rs = stmt.executeQuery()

            if (rs.next()) {
                val xmlData = rs.getString("EventData")
                if (xmlData != null && xmlData.isNotBlank()) {
                    val events = parseXmlEvents(xmlData)
                    if (events.isNotEmpty()) {
                        onEventsReceived(events)
                    }
                }
            }

            rs.close()
            stmt.close()
        } catch (e: Exception) {
            LOG.error("Failed to poll events", e)
        }
    }

    /**
     * Parse XML events from ring buffer
     */
    private fun parseXmlEvents(xmlData: String): List<ProfilerEvent> {
        val events = mutableListOf<ProfilerEvent>()

        try {
            val factory = DocumentBuilderFactory.newInstance()
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(org.xml.sax.InputSource(StringReader(xmlData)))

            val eventNodes = doc.getElementsByTagName("event")

            for (i in 0 until eventNodes.length) {
                val eventNode = eventNodes.item(i) as Element

                val event = ProfilerEvent(
                    name = eventNode.getAttribute("name") ?: "",
                    timestamp = eventNode.getAttribute("timestamp") ?: "",
                    values = mutableMapOf()
                )

                // Parse <data> fields (event-specific fields)
                val dataNodes = eventNode.getElementsByTagName("data")
                for (j in 0 until dataNodes.length) {
                    val dataNode = dataNodes.item(j) as Element
                    val name = dataNode.getAttribute("name")
                    val valueNode = dataNode.getElementsByTagName("value").item(0)
                    val value = valueNode?.textContent ?: ""

                    if (name.isNotBlank()) {
                        event.values[name] = value
                    }
                }

                // Parse <action> fields (global fields added to every event)
                val actionNodes = eventNode.getElementsByTagName("action")
                for (j in 0 until actionNodes.length) {
                    val actionNode = actionNodes.item(j) as Element
                    val name = actionNode.getAttribute("name")
                    val valueNode = actionNode.getElementsByTagName("value").item(0)
                    val value = valueNode?.textContent ?: ""

                    if (name.isNotBlank()) {
                        event.values[name] = value
                    }
                }

                events.add(event)
            }

            LOG.info("Parsed ${events.size} events from ring buffer")
        } catch (e: Exception) {
            LOG.error("Failed to parse XML events", e)
        }

        return events
    }
}
