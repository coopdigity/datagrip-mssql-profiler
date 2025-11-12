package com.github.sqlserverprofiler.xevents

import com.intellij.database.remote.jdbc.RemoteConnection
import com.intellij.openapi.diagnostic.Logger
import java.sql.SQLException

/**
 * Manages SQL Server Extended Events sessions
 */
class XEventSessionManager(
    private val remoteConnection: RemoteConnection,
    private val isAzureSQL: Boolean = false
) {
    companion object {
        private val LOG = Logger.getInstance(XEventSessionManager::class.java)

        // Standard XEvent session template for on-premises SQL Server
        private const val STANDARD_TEMPLATE = """
CREATE EVENT SESSION [{sessionName}] ON SERVER
ADD EVENT sqlserver.sql_batch_completed(
    ACTION(
        package0.event_sequence,
        sqlserver.client_app_name,
        sqlserver.client_pid,
        sqlserver.client_hostname,
        sqlserver.database_id,
        sqlserver.database_name,
        sqlserver.nt_username,
        sqlserver.query_hash,
        sqlserver.server_principal_name,
        sqlserver.session_id
    )
    WHERE ([package0].[equal_boolean]([sqlserver].[is_system],(0)))
),
ADD EVENT sqlserver.rpc_completed(
    ACTION(
        package0.event_sequence,
        sqlserver.client_app_name,
        sqlserver.client_pid,
        sqlserver.client_hostname,
        sqlserver.database_id,
        sqlserver.database_name,
        sqlserver.nt_username,
        sqlserver.query_hash,
        sqlserver.server_principal_name,
        sqlserver.session_id
    )
    WHERE ([package0].[equal_boolean]([sqlserver].[is_system],(0)))
)
ADD TARGET package0.ring_buffer(
    SET max_events_limit=(1000)
)
WITH (
    MAX_MEMORY = 4096 KB,
    EVENT_RETENTION_MODE = ALLOW_SINGLE_EVENT_LOSS,
    MAX_DISPATCH_LATENCY = 5 SECONDS,
    MAX_EVENT_SIZE = 0 KB,
    MEMORY_PARTITION_MODE = PER_CPU,
    TRACK_CAUSALITY = ON,
    STARTUP_STATE = OFF
)
"""

        // Azure SQL Database template (uses ON DATABASE instead of ON SERVER)
        private const val AZURE_TEMPLATE = """
CREATE EVENT SESSION [{sessionName}] ON DATABASE
ADD EVENT sqlserver.sql_batch_completed(
    ACTION(
        package0.event_sequence,
        sqlserver.client_app_name,
        sqlserver.client_pid,
        sqlserver.client_hostname,
        sqlserver.database_id,
        sqlserver.database_name,
        sqlserver.username,
        sqlserver.query_hash,
        sqlserver.session_id
    )
    WHERE ([package0].[equal_boolean]([sqlserver].[is_system],(0)))
),
ADD EVENT sqlserver.rpc_completed(
    ACTION(
        package0.event_sequence,
        sqlserver.client_app_name,
        sqlserver.client_pid,
        sqlserver.client_hostname,
        sqlserver.database_id,
        sqlserver.database_name,
        sqlserver.username,
        sqlserver.query_hash,
        sqlserver.session_id
    )
    WHERE ([package0].[equal_boolean]([sqlserver].[is_system],(0)))
)
ADD TARGET package0.ring_buffer(
    SET max_events_limit=(1000)
)
WITH (
    MAX_MEMORY = 4096 KB,
    EVENT_RETENTION_MODE = ALLOW_SINGLE_EVENT_LOSS,
    MAX_DISPATCH_LATENCY = 5 SECONDS,
    MAX_EVENT_SIZE = 0 KB,
    MEMORY_PARTITION_MODE = NONE,
    TRACK_CAUSALITY = ON,
    STARTUP_STATE = OFF
)
"""
    }

    private val scope = if (isAzureSQL) "DATABASE" else "SERVER"

    /**
     * Create an XEvent session
     */
    fun createSession(sessionName: String): Boolean {
        val template = if (isAzureSQL) AZURE_TEMPLATE else STANDARD_TEMPLATE
        val sql = template.replace("{sessionName}", sessionName)

        return try {
            val stmt = remoteConnection.createStatement()
            stmt.execute(sql)
            stmt.close()
            LOG.info("Created XEvent session: $sessionName")
            true
        } catch (e: SQLException) {
            LOG.error("Failed to create XEvent session: $sessionName", e)
            false
        }
    }

    /**
     * Start an XEvent session
     */
    fun startSession(sessionName: String): Boolean {
        val sql = "ALTER EVENT SESSION [$sessionName] ON $scope STATE = START"
        return executeCommand(sql, "start session $sessionName")
    }

    /**
     * Stop an XEvent session
     */
    fun stopSession(sessionName: String): Boolean {
        val sql = "ALTER EVENT SESSION [$sessionName] ON $scope STATE = STOP"
        return executeCommand(sql, "stop session $sessionName")
    }

    /**
     * Drop an XEvent session
     */
    fun dropSession(sessionName: String): Boolean {
        val sql = "DROP EVENT SESSION [$sessionName] ON $scope"
        return executeCommand(sql, "drop session $sessionName")
    }

    /**
     * Check if session exists
     */
    fun sessionExists(sessionName: String): Boolean {
        val dmv = if (isAzureSQL) "sys.dm_xe_database_sessions" else "sys.dm_xe_sessions"
        val sql = "SELECT COUNT(*) FROM $dmv WHERE name = ?"

        return try {
            val stmt = remoteConnection.prepareStatement(sql)
            stmt.setString(1, sessionName)
            val rs = stmt.executeQuery()
            val exists = rs.next() && rs.getInt(1) > 0
            rs.close()
            stmt.close()
            exists
        } catch (e: SQLException) {
            LOG.error("Failed to check if session exists: $sessionName", e)
            false
        }
    }

    private fun executeCommand(sql: String, description: String): Boolean {
        return try {
            val stmt = remoteConnection.createStatement()
            stmt.execute(sql)
            stmt.close()
            LOG.info("Successfully executed: $description")
            true
        } catch (e: SQLException) {
            LOG.error("Failed to $description", e)
            false
        }
    }
}
