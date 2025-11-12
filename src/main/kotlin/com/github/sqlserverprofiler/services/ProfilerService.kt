package com.github.sqlserverprofiler.services

import com.github.sqlserverprofiler.models.ProfilerEvent
import com.github.sqlserverprofiler.polling.EventPoller
import com.github.sqlserverprofiler.xevents.XEventSessionManager
import com.intellij.database.dataSource.DatabaseConnectionManager
import com.intellij.database.dataSource.LocalDataSource
import com.intellij.database.psi.DbDataSource
import com.intellij.database.psi.DbPsiFacade
import com.intellij.database.remote.jdbc.RemoteConnection
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project

/**
 * Main service for managing SQL Server profiling sessions
 */
@Service(Service.Level.PROJECT)
class ProfilerService(private val project: Project) : Disposable {

    companion object {
        private val LOG = Logger.getInstance(ProfilerService::class.java)

        fun getInstance(project: Project): ProfilerService {
            return project.getService(ProfilerService::class.java)
        }
    }

    var onEventsReceived: ((List<ProfilerEvent>) -> Unit)? = null
    var onDatabasesDiscovered: ((List<String>) -> Unit)? = null

    private var isRunning = false
    private var sessionName: String? = null
    private var remoteConnection: RemoteConnection? = null
    private var sessionManager: XEventSessionManager? = null
    private var eventPoller: EventPoller? = null

    /**
     * Start profiling on the given connection name
     */
    fun startProfiling(connectionName: String) {
        if (isRunning) {
            LOG.warn("Profiling is already running")
            return
        }

        LOG.info("Starting profiling for connection: $connectionName")

        // Run connection establishment in background thread to avoid blocking UI
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                // Find the data source by name
                val dbPsiFacade = DbPsiFacade.getInstance(project)
                val dataSource = dbPsiFacade.dataSources.find { it.name == connectionName }

                if (dataSource == null) {
                    LOG.error("Data source not found: $connectionName")
                    return@executeOnPooledThread
                }

                // Get LocalDataSource
                val localDataSource = dataSource.delegate as? LocalDataSource
                if (localDataSource == null) {
                    LOG.error("Not a LocalDataSource: $connectionName")
                    return@executeOnPooledThread
                }

                LOG.info("Getting existing connection from DatabaseConnectionManager...")

                // Get the connection manager
                val connectionManager = DatabaseConnectionManager.getInstance()

                // Build a connection request - this uses DataGrip's authentication
                LOG.info("Requesting connection from DataGrip...")
                val connectionRequest = connectionManager.build(project, localDataSource)

                LOG.info("ConnectionRequest type: ${connectionRequest.javaClass.name}")
                LOG.info("ConnectionRequest superclass: ${connectionRequest.javaClass.superclass?.name}")
                LOG.info("ConnectionRequest interfaces: ${connectionRequest.javaClass.interfaces.map { it.name }.joinToString()}")
                LOG.info("All methods on connectionRequest:")
                connectionRequest.javaClass.methods.forEach { method ->
                    LOG.info("  ${method.name}(${method.parameterTypes.map { it.simpleName }.joinToString()}) -> ${method.returnType.simpleName}")
                }

                // Use createBlocking() to get a GuardedRef to the connection
                // This requires running with a ProgressIndicator
                LOG.info("Calling createBlocking() to get connection...")
                val guardedRef = try {
                    com.intellij.openapi.progress.ProgressManager.getInstance().runProcessWithProgressSynchronously<Any?, Exception>(
                        {
                            val createBlockingMethod = connectionRequest.javaClass.getMethod("createBlocking")
                            createBlockingMethod.invoke(connectionRequest)
                        },
                        "Connecting to SQL Server...",
                        true,
                        project
                    )
                } catch (e: Exception) {
                    LOG.error("Failed to call createBlocking()", e)
                    null
                }

                if (guardedRef == null) {
                    LOG.error("createBlocking() returned null")
                    return@executeOnPooledThread
                }

                LOG.info("GuardedRef type: ${guardedRef.javaClass.name}")
                LOG.info("GuardedRef methods:")
                guardedRef.javaClass.methods.forEach { method ->
                    LOG.info("  ${method.name}(${method.parameterTypes.map { it.simpleName }.joinToString()}) -> ${method.returnType.simpleName}")
                }

                // Get the actual connection from GuardedRef
                val dbConnection = try {
                    val getMethod = guardedRef.javaClass.methods.find {
                        it.name == "get" || it.name == "getValue" || it.name == "getResource"
                    }

                    if (getMethod != null) {
                        LOG.info("Getting connection from GuardedRef using ${getMethod.name}...")
                        getMethod.invoke(guardedRef)
                    } else {
                        LOG.error("Could not find get method on GuardedRef")
                        LOG.error("Available methods: ${guardedRef.javaClass.methods.map { it.name }.joinToString()}")
                        null
                    }
                } catch (e: Exception) {
                    LOG.error("Failed to get connection from GuardedRef", e)
                    null
                }

                if (dbConnection == null) {
                    LOG.error("Could not get connection from GuardedRef")
                    return@executeOnPooledThread
                }

                LOG.info("Got connection object: ${dbConnection.javaClass.name}")
                LOG.info("Connection methods:")
                dbConnection.javaClass.methods.forEach { method ->
                    LOG.info("  ${method.name}(${method.parameterTypes.map { it.simpleName }.joinToString()}) -> ${method.returnType.simpleName}")
                }

                // Get RemoteConnection from SimpleDatabaseConnection
                // RemoteConnection is DataGrip's wrapper, not a standard JDBC Connection
                LOG.info("Getting RemoteConnection...")
                this.remoteConnection = try {
                    val getRemoteConnMethod = dbConnection.javaClass.getMethod("getRemoteConnection")
                    getRemoteConnMethod.invoke(dbConnection) as? RemoteConnection
                } catch (e: Exception) {
                    LOG.error("Failed to get RemoteConnection", e)
                    null
                }

                if (this.remoteConnection == null) {
                    LOG.error("Could not get RemoteConnection")
                    return@executeOnPooledThread
                }

                LOG.info("Successfully got RemoteConnection from DataGrip!")
                LOG.info("RemoteConnection class: ${this.remoteConnection!!.javaClass.name}")

                // Detect if this is Azure SQL
                val isAzureSQL = detectAzureSQL()

                // Generate unique session name
                sessionName = "DataGripProfiler_${System.currentTimeMillis()}"

                // Create XEvent session manager
                this.sessionManager = XEventSessionManager(this.remoteConnection!!, isAzureSQL)

                // Create and start XEvent session
                LOG.info("Creating XEvent session: $sessionName")
                val created = this.sessionManager!!.createSession(sessionName!!)
                if (!created) {
                    LOG.error("Failed to create XEvent session - check SQL Server permissions")
                    LOG.error("User needs VIEW SERVER STATE and ALTER ANY EVENT SESSION permissions")
                    cleanup()
                    return@executeOnPooledThread
                }
                LOG.info("XEvent session created successfully")

                LOG.info("Starting XEvent session: $sessionName")
                val started = this.sessionManager!!.startSession(sessionName!!)
                if (!started) {
                    LOG.error("Failed to start XEvent session")
                    this.sessionManager!!.dropSession(sessionName!!)
                    cleanup()
                    return@executeOnPooledThread
                }
                LOG.info("XEvent session started successfully")

                // Fetch available databases from sys.databases
                LOG.info("Fetching available databases from sys.databases")
                val databases = fetchDatabases()
                LOG.info("Found ${databases.size} databases: ${databases.joinToString()}")

                // Start event poller
                LOG.info("Starting event poller (polling every 2 seconds)")
                eventPoller = EventPoller(this.remoteConnection!!, sessionName!!, isAzureSQL) { events ->
                    LOG.info("Received ${events.size} events from poller")
                    // Forward events to UI
                    onEventsReceived?.invoke(events)
                }
                eventPoller!!.start(intervalSeconds = 2)

                // Notify UI about available databases
                onDatabasesDiscovered?.invoke(databases)

                isRunning = true
                LOG.info("Profiling started successfully! Session: $sessionName, Azure SQL: $isAzureSQL")

            } catch (e: Exception) {
                LOG.error("Failed to start profiling", e)
                cleanup()
            }
        }
    }

    /**
     * Stop profiling and cleanup
     */
    fun stopProfiling() {
        if (!isRunning) return

        LOG.info("Stopping profiling session: $sessionName")

        try {
            // Stop event poller
            eventPoller?.stop()

            // Stop and drop XEvent session
            sessionName?.let { name ->
                sessionManager?.stopSession(name)
                sessionManager?.dropSession(name)
            }

            cleanup()

        } catch (e: Exception) {
            LOG.error("Error stopping profiling", e)
        } finally {
            isRunning = false
            LOG.info("Profiling stopped")
        }
    }

    /**
     * Check if profiling is currently active
     */
    fun isActive(): Boolean = isRunning

    /**
     * Fetch list of databases from sys.databases
     */
    private fun fetchDatabases(): List<String> {
        return try {
            val stmt = remoteConnection?.createStatement()
            val rs = stmt?.executeQuery("SELECT name FROM sys.databases ORDER BY name")
            val databases = mutableListOf<String>()

            while (rs != null && rs.next()) {
                val dbName = rs.getString("name")
                if (!dbName.isNullOrBlank()) {
                    databases.add(dbName)
                }
            }

            rs?.close()
            stmt?.close()

            databases
        } catch (e: Exception) {
            LOG.error("Failed to fetch databases from sys.databases", e)
            emptyList()
        }
    }

    /**
     * Detect if connected to Azure SQL Database
     */
    private fun detectAzureSQL(): Boolean {
        return try {
            val stmt = remoteConnection?.createStatement()
            val rs = stmt?.executeQuery("SELECT SERVERPROPERTY('EngineEdition') AS Edition")
            if (rs != null && rs.next()) {
                val edition = rs.getInt(1)
                rs.close()
                stmt?.close()
                // Edition 5 = Azure SQL Database
                edition == 5
            } else {
                rs?.close()
                stmt?.close()
                false
            }
        } catch (e: Exception) {
            LOG.warn("Failed to detect Azure SQL, assuming on-premises", e)
            false
        }
    }

    /**
     * Cleanup resources
     */
    private fun cleanup() {
        eventPoller = null
        sessionManager = null
        sessionName = null

        // DON'T close the RemoteConnection - it belongs to DataGrip's session manager
        // Just release our reference
        remoteConnection = null

        LOG.info("Cleanup completed")
    }

    /**
     * Called when the project is disposed
     */
    override fun dispose() {
        stopProfiling()
        LOG.info("ProfilerService disposed")
    }
}
