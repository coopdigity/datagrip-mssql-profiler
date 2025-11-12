package com.github.sqlserverprofiler.toolwindow

import com.github.sqlserverprofiler.models.ProfilerEvent
import com.github.sqlserverprofiler.services.ProfilerService
import com.intellij.database.dataSource.LocalDataSource
import com.intellij.database.psi.DbPsiFacade
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.table.JBTable
import java.awt.*
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import javax.swing.*
import javax.swing.Timer
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.table.DefaultTableModel
import javax.swing.table.TableRowSorter

/**
 * Factory for creating the SQL Server Profiler tool window
 */
class ProfilerToolWindowFactory : ToolWindowFactory {

    companion object {
        private val LOG = Logger.getInstance(ProfilerToolWindowFactory::class.java)
    }

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        LOG.info("Creating SQL Server Profiler tool window")

        val profilerPanel = ProfilerPanel(project)
        val contentFactory = ContentFactory.getInstance()
        val content = contentFactory.createContent(profilerPanel, "", false)
        toolWindow.contentManager.addContent(content)
    }

    override fun shouldBeAvailable(project: Project): Boolean = true
}

/**
 * Main panel for the profiler tool window
 */
class ProfilerPanel(private val project: Project) : JPanel(BorderLayout()) {

    companion object {
        private val LOG = Logger.getInstance(ProfilerPanel::class.java)

        // Column definitions matching Azure Data Studio profiler
        private val COLUMN_NAMES = arrayOf(
            "EventClass",
            "TextData",
            "ApplicationName",
            "NTUserName",
            "LoginName",
            "CPU",
            "Reads",
            "Writes",
            "Duration",
            "ClientProcessID",
            "SPID",
            "StartTime",
            "DatabaseName"
        )
    }

    private val profilerService = ProfilerService.getInstance(project)
    private val connectionComboBox = JComboBox<String>()
    private val startButton = JButton("Start")
    private val pauseButton = JButton("Pause")
    private val stopButton = JButton("Stop")
    private val clearButton = JButton("Clear")
    private val exportButton = JButton("Export CSV")
    private var isPaused = false

    private val tableModel = object : DefaultTableModel(COLUMN_NAMES, 0) {
        override fun isCellEditable(row: Int, column: Int) = false
    }
    private val table = JBTable(tableModel)
    private val tableRowSorter = TableRowSorter(tableModel)

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS")

    // Filtering components
    private val textSearchField = JBTextField()
    private val databaseFilterButton = JButton("Databases: All")
    private val eventTypeFilterButton = JButton("Event Types: All")

    // Details panel
    private val detailsPanel = JPanel(BorderLayout())
    private val detailsTextArea = JTextArea()
    private val copyJsonButton = JButton("Copy as JSON")
    private val copyStatusLabel = JLabel("")

    // All events (unfiltered)
    private val allEvents = mutableListOf<ProfilerEvent>()
    private var selectedEvent: ProfilerEvent? = null

    // Available databases and event types (for filter dropdowns)
    private val availableDatabases = mutableSetOf<String>()
    private val availableEventTypes = mutableSetOf<String>()
    private val selectedDatabases = mutableSetOf<String>()
    private val selectedEventTypes = mutableSetOf<String>()

    init {
        setupUI()
        loadDataSources()
        setupEventListener()
    }

    private fun setupUI() {
        // Main layout - split between table and details panel
        val splitPane = JSplitPane(JSplitPane.HORIZONTAL_SPLIT)
        splitPane.resizeWeight = 1.0  // Table gets all space initially (details hidden)

        // Left side - table with toolbar
        val tablePanel = JPanel(BorderLayout())

        // Create two-row toolbar
        val toolbarContainer = JPanel()
        toolbarContainer.layout = BoxLayout(toolbarContainer, BoxLayout.Y_AXIS)

        // First row - Connection and control buttons
        val controlToolbar = JPanel()
        controlToolbar.layout = BoxLayout(controlToolbar, BoxLayout.X_AXIS)

        stopButton.isEnabled = false
        pauseButton.isEnabled = false
        clearButton.isEnabled = true

        startButton.addActionListener {
            val selectedConnection = connectionComboBox.selectedItem as? String
            if (selectedConnection != null && selectedConnection != "No SQL Server connections") {
                LOG.info("Start button clicked for connection: $selectedConnection")
                profilerService.startProfiling(selectedConnection)
                startButton.isEnabled = false
                pauseButton.isEnabled = true
                stopButton.isEnabled = true
                connectionComboBox.isEnabled = false
                isPaused = false
                pauseButton.text = "Pause"
            }
        }

        pauseButton.addActionListener {
            isPaused = !isPaused
            pauseButton.text = if (isPaused) "Resume" else "Pause"
            LOG.info("Profiling ${if (isPaused) "paused" else "resumed"}")
        }

        stopButton.addActionListener {
            LOG.info("Stop button clicked")
            profilerService.stopProfiling()
            startButton.isEnabled = true
            pauseButton.isEnabled = false
            stopButton.isEnabled = false
            connectionComboBox.isEnabled = true
            isPaused = false
            pauseButton.text = "Pause"
        }

        clearButton.addActionListener {
            LOG.info("Clear button clicked")
            tableModel.rowCount = 0
            allEvents.clear()
            availableDatabases.clear()
            availableEventTypes.clear()
            selectedDatabases.clear()
            selectedEventTypes.clear()
            updateDetailsPanel(null)
        }

        exportButton.addActionListener {
            exportToCSV()
        }

        // Setup filter dropdowns
        setupFilterDropdowns()

        // Add components to first toolbar row
        controlToolbar.add(Box.createHorizontalStrut(10))  // Left padding
        controlToolbar.add(JBLabel("Connection:"))
        controlToolbar.add(Box.createHorizontalStrut(5))
        connectionComboBox.preferredSize = Dimension(200, 30)
        connectionComboBox.maximumSize = Dimension(200, 30)
        controlToolbar.add(connectionComboBox)
        controlToolbar.add(Box.createHorizontalStrut(10))
        controlToolbar.add(startButton)
        controlToolbar.add(Box.createHorizontalStrut(5))
        controlToolbar.add(pauseButton)
        controlToolbar.add(Box.createHorizontalStrut(5))
        controlToolbar.add(stopButton)
        controlToolbar.add(Box.createHorizontalStrut(5))
        controlToolbar.add(clearButton)
        controlToolbar.add(Box.createHorizontalStrut(10))
        controlToolbar.add(exportButton)
        controlToolbar.add(Box.createHorizontalGlue())

        // Second row - Filters
        val filterToolbar = JPanel()
        filterToolbar.layout = BoxLayout(filterToolbar, BoxLayout.X_AXIS)

        filterToolbar.add(Box.createHorizontalStrut(10))  // Left padding
        filterToolbar.add(JBLabel("Text Search:"))
        filterToolbar.add(Box.createHorizontalStrut(5))
        textSearchField.preferredSize = Dimension(350, 30)
        textSearchField.maximumSize = Dimension(350, 30)
        textSearchField.toolTipText = "Search in all columns"
        textSearchField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = applyFilters()
            override fun removeUpdate(e: DocumentEvent?) = applyFilters()
            override fun changedUpdate(e: DocumentEvent?) = applyFilters()
        })
        filterToolbar.add(textSearchField)
        filterToolbar.add(Box.createHorizontalStrut(10))
        filterToolbar.add(databaseFilterButton)
        filterToolbar.add(Box.createHorizontalStrut(5))
        filterToolbar.add(eventTypeFilterButton)
        filterToolbar.add(Box.createHorizontalGlue())

        // Add both rows to container
        toolbarContainer.add(controlToolbar)
        toolbarContainer.add(Box.createVerticalStrut(5))
        toolbarContainer.add(filterToolbar)

        tablePanel.add(toolbarContainer, BorderLayout.NORTH)

        // Table for displaying events
        table.autoResizeMode = JBTable.AUTO_RESIZE_OFF
        table.rowSorter = tableRowSorter
        table.selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION

        // Add table selection listener
        table.selectionModel.addListSelectionListener { e ->
            if (!e.valueIsAdjusting) {
                val selectedRow = table.selectedRow
                if (selectedRow >= 0) {
                    val modelRow = table.convertRowIndexToModel(selectedRow)
                    if (modelRow < allEvents.size) {
                        showDetailsPanel(allEvents[modelRow])
                    }
                } else {
                    hideDetailsPanel()
                }
            }
        }

        // Set column widths
        table.columnModel.getColumn(0).preferredWidth = 120  // EventClass
        table.columnModel.getColumn(1).preferredWidth = 400  // TextData
        table.columnModel.getColumn(2).preferredWidth = 150  // ApplicationName
        table.columnModel.getColumn(3).preferredWidth = 100  // NTUserName
        table.columnModel.getColumn(4).preferredWidth = 100  // LoginName
        table.columnModel.getColumn(5).preferredWidth = 60   // CPU
        table.columnModel.getColumn(6).preferredWidth = 80   // Reads
        table.columnModel.getColumn(7).preferredWidth = 80   // Writes
        table.columnModel.getColumn(8).preferredWidth = 80   // Duration
        table.columnModel.getColumn(9).preferredWidth = 100  // ClientProcessID
        table.columnModel.getColumn(10).preferredWidth = 60  // SPID
        table.columnModel.getColumn(11).preferredWidth = 150 // StartTime
        table.columnModel.getColumn(12).preferredWidth = 120 // DatabaseName

        val scrollPane = JBScrollPane(table)
        tablePanel.add(scrollPane, BorderLayout.CENTER)

        splitPane.leftComponent = tablePanel

        // Right side - details panel
        setupDetailsPanel()
        splitPane.rightComponent = detailsPanel

        add(splitPane, BorderLayout.CENTER)
    }

    private fun setupFilterDropdowns() {
        // Database filter dropdown
        databaseFilterButton.addActionListener { event ->
            showCheckboxDropdown(
                databaseFilterButton,
                availableDatabases.sorted(),
                selectedDatabases,
                "Databases"
            ) { updateDatabaseFilterLabel() }
        }

        // Event type filter dropdown
        eventTypeFilterButton.addActionListener { event ->
            showCheckboxDropdown(
                eventTypeFilterButton,
                availableEventTypes.sorted(),
                selectedEventTypes,
                "Event Types"
            ) { updateEventTypeFilterLabel() }
        }
    }

    private fun showCheckboxDropdown(
        button: JButton,
        items: List<String>,
        selectedItems: MutableSet<String>,
        title: String,
        onUpdate: () -> Unit
    ) {
        val popup = JPopupMenu()
        popup.layout = BorderLayout()

        // Top panel with filter and buttons
        val topPanel = JPanel()
        topPanel.layout = BoxLayout(topPanel, BoxLayout.Y_AXIS)

        // Filter text field
        val filterField = JBTextField()
        filterField.toolTipText = "Filter $title"
        val filterPanel = JPanel(BorderLayout())
        filterPanel.add(JBLabel("Filter:"), BorderLayout.WEST)
        filterPanel.add(filterField, BorderLayout.CENTER)
        filterPanel.border = BorderFactory.createEmptyBorder(5, 5, 5, 5)
        topPanel.add(filterPanel)

        // Select All / Deselect All buttons
        val buttonPanel = JPanel(FlowLayout(FlowLayout.LEFT))
        val selectAllButton = JButton("Select All")
        val deselectAllButton = JButton("Deselect All")
        buttonPanel.add(selectAllButton)
        buttonPanel.add(deselectAllButton)
        topPanel.add(buttonPanel)

        popup.add(topPanel, BorderLayout.NORTH)

        // Scrollable panel for checkboxes
        val checkboxPanel = JPanel()
        checkboxPanel.layout = BoxLayout(checkboxPanel, BoxLayout.Y_AXIS)

        // Create all checkboxes
        val allCheckboxes = mutableListOf<Pair<String, JCheckBox>>()
        items.forEach { item ->
            val checkbox = JCheckBox(item, selectedItems.contains(item))
            checkbox.addActionListener {
                if (checkbox.isSelected) {
                    selectedItems.add(item)
                } else {
                    selectedItems.remove(item)
                }
                onUpdate()
                applyFilters()
            }
            allCheckboxes.add(item to checkbox)
            checkboxPanel.add(checkbox)
        }

        val scrollPane = JScrollPane(checkboxPanel)
        scrollPane.preferredSize = Dimension(250, 300)
        scrollPane.verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
        scrollPane.horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        popup.add(scrollPane, BorderLayout.CENTER)

        // Filter functionality
        filterField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = updateFilter()
            override fun removeUpdate(e: DocumentEvent?) = updateFilter()
            override fun changedUpdate(e: DocumentEvent?) = updateFilter()

            fun updateFilter() {
                val filterText = filterField.text.lowercase()
                checkboxPanel.removeAll()
                allCheckboxes.forEach { (item, checkbox) ->
                    if (filterText.isEmpty() || item.lowercase().contains(filterText)) {
                        checkboxPanel.add(checkbox)
                    }
                }
                checkboxPanel.revalidate()
                checkboxPanel.repaint()
            }
        })

        // Select All / Deselect All actions
        selectAllButton.addActionListener {
            val filterText = filterField.text.lowercase()
            allCheckboxes.forEach { (item, checkbox) ->
                if (filterText.isEmpty() || item.lowercase().contains(filterText)) {
                    checkbox.isSelected = true
                    selectedItems.add(item)
                }
            }
            onUpdate()
            applyFilters()
        }

        deselectAllButton.addActionListener {
            val filterText = filterField.text.lowercase()
            allCheckboxes.forEach { (item, checkbox) ->
                if (filterText.isEmpty() || item.lowercase().contains(filterText)) {
                    checkbox.isSelected = false
                    selectedItems.remove(item)
                }
            }
            onUpdate()
            applyFilters()
        }

        popup.show(button, 0, button.height)
    }

    private fun updateDatabaseFilterLabel() {
        databaseFilterButton.text = when {
            selectedDatabases.isEmpty() -> "Databases: All"
            selectedDatabases.size == availableDatabases.size -> "Databases: All"
            else -> "Databases: ${selectedDatabases.size}"
        }
    }

    private fun updateEventTypeFilterLabel() {
        eventTypeFilterButton.text = when {
            selectedEventTypes.isEmpty() -> "Event Types: All"
            selectedEventTypes.size == availableEventTypes.size -> "Event Types: All"
            else -> "Event Types: ${selectedEventTypes.size}"
        }
    }

    private fun setupDetailsPanel() {
        detailsPanel.border = BorderFactory.createTitledBorder("Event Details")
        detailsPanel.preferredSize = Dimension(400, 0)

        // Initially hidden
        detailsPanel.isVisible = false
    }

    private fun showDetailsPanel(event: ProfilerEvent) {
        updateDetailsPanel(event)
        if (!detailsPanel.isVisible) {
            detailsPanel.isVisible = true
            (detailsPanel.parent as? JSplitPane)?.let { splitPane ->
                splitPane.resizeWeight = 0.7
                splitPane.setDividerLocation(0.7)
            }
        }
    }

    private fun hideDetailsPanel() {
        detailsPanel.isVisible = false
        (detailsPanel.parent as? JSplitPane)?.let { splitPane ->
            splitPane.resizeWeight = 1.0
            splitPane.setDividerLocation(1.0)
        }
    }

    private fun updateDetailsPanel(event: ProfilerEvent?) {
        selectedEvent = event
        detailsPanel.removeAll()

        if (event == null) {
            detailsPanel.add(JBLabel("Select an event to view details"), BorderLayout.CENTER)
        } else {
            // Top panel with copy button, hide button, and status label
            val topPanel = JPanel(BorderLayout())

            val buttonPanel = JPanel(FlowLayout(FlowLayout.RIGHT))

            copyJsonButton.addActionListener {
                val json = buildEventJson(event)
                val clipboard = Toolkit.getDefaultToolkit().systemClipboard
                clipboard.setContents(StringSelection(json), null)
                showCopyStatus("Event copied as JSON!")
                LOG.info("Copied event as JSON to clipboard")
            }
            buttonPanel.add(copyJsonButton)

            val hideButton = JButton("✕")  // X to close/hide panel
            hideButton.toolTipText = "Hide details panel"
            hideButton.preferredSize = Dimension(45, 25)
            hideButton.addActionListener {
                table.clearSelection()
                hideDetailsPanel()
            }
            buttonPanel.add(hideButton)

            topPanel.add(buttonPanel, BorderLayout.EAST)

            copyStatusLabel.foreground = Color(0, 150, 0)
            topPanel.add(copyStatusLabel, BorderLayout.CENTER)

            detailsPanel.add(topPanel, BorderLayout.NORTH)

            // Details list
            val detailsList = JPanel()
            detailsList.layout = BoxLayout(detailsList, BoxLayout.Y_AXIS)

            // Add event name
            addDetailRow(detailsList, "Event Name", event.name)
            addDetailRow(detailsList, "Timestamp", event.timestamp)

            // Add all event values
            event.values.entries.sortedBy { it.key }.forEach { (key, value) ->
                addDetailRow(detailsList, key, value.toString())
            }

            val detailsScroll = JBScrollPane(detailsList)
            detailsPanel.add(detailsScroll, BorderLayout.CENTER)
        }

        detailsPanel.revalidate()
        detailsPanel.repaint()
    }

    private fun addDetailRow(panel: JPanel, label: String, value: String) {
        val rowPanel = JPanel(BorderLayout())
        rowPanel.border = BorderFactory.createEmptyBorder(2, 5, 2, 5)

        // Create clickable label
        val labelComponent = JBLabel("<html><b>$label:</b></html>")
        labelComponent.preferredSize = Dimension(150, 20)
        labelComponent.verticalAlignment = SwingConstants.TOP
        rowPanel.add(labelComponent, BorderLayout.WEST)

        // Create clickable value with wrapping - use HTML for word wrap
        val escapedValue = value.replace("<", "&lt;").replace(">", "&gt;").replace("&", "&amp;")
        val valueLabel = JLabel("<html><a href=''>${escapedValue}</a></html>")
        valueLabel.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        valueLabel.toolTipText = "Click to copy"
        valueLabel.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent?) {
                val clipboard = Toolkit.getDefaultToolkit().systemClipboard
                clipboard.setContents(StringSelection(value), null)
                showCopyStatus("'$label' copied to clipboard!")
                LOG.info("Copied $label to clipboard")
            }
        })
        rowPanel.add(valueLabel, BorderLayout.CENTER)

        panel.add(rowPanel)
    }

    private fun showCopyStatus(message: String) {
        copyStatusLabel.text = message

        // Clear status after 3 seconds
        Timer(3000) {
            ApplicationManager.getApplication().invokeLater {
                copyStatusLabel.text = ""
            }
        }.apply {
            isRepeats = false
            start()
        }
    }

    private fun buildEventJson(event: ProfilerEvent): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"name\": \"${event.name}\",\n")
        sb.append("  \"timestamp\": \"${event.timestamp}\",\n")
        sb.append("  \"values\": {\n")

        val entries = event.values.entries.toList()
        entries.forEachIndexed { index, (key, value) ->
            sb.append("    \"$key\": \"$value\"")
            if (index < entries.size - 1) sb.append(",")
            sb.append("\n")
        }

        sb.append("  }\n")
        sb.append("}")
        return sb.toString()
    }

    private fun exportToCSV() {
        val fileChooser = JFileChooser()
        fileChooser.dialogTitle = "Export to CSV"
        fileChooser.selectedFile = File("profiler_events_${System.currentTimeMillis()}.csv")

        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            val file = fileChooser.selectedFile
            try {
                file.bufferedWriter().use { writer ->
                    // Write header
                    writer.write(COLUMN_NAMES.joinToString(","))
                    writer.newLine()

                    // Write data (only visible rows after filtering)
                    for (row in 0 until tableModel.rowCount) {
                        val rowData = mutableListOf<String>()
                        for (col in 0 until tableModel.columnCount) {
                            val value = tableModel.getValueAt(row, col)?.toString() ?: ""
                            // Escape quotes and wrap in quotes if contains comma
                            val escaped = if (value.contains(",") || value.contains("\"")) {
                                "\"${value.replace("\"", "\"\"")}\""
                            } else {
                                value
                            }
                            rowData.add(escaped)
                        }
                        writer.write(rowData.joinToString(","))
                        writer.newLine()
                    }
                }
                LOG.info("Exported ${tableModel.rowCount} rows to $file")
                JOptionPane.showMessageDialog(
                    this,
                    "Exported ${tableModel.rowCount} rows to ${file.name}",
                    "Export Successful",
                    JOptionPane.INFORMATION_MESSAGE
                )
            } catch (e: Exception) {
                LOG.error("Failed to export to CSV", e)
                JOptionPane.showMessageDialog(
                    this,
                    "Failed to export: ${e.message}",
                    "Export Failed",
                    JOptionPane.ERROR_MESSAGE
                )
            }
        }
    }

    private fun setupEventListener() {
        profilerService.onEventsReceived = { events ->
            // Update UI on EDT
            ApplicationManager.getApplication().invokeLater {
                addEventsToTable(events)
            }
        }

        profilerService.onDatabasesDiscovered = { databases ->
            // Update UI on EDT
            ApplicationManager.getApplication().invokeLater {
                availableDatabases.clear()
                availableDatabases.addAll(databases)
                updateFilterLists()
                LOG.info("Populated database filter with ${databases.size} databases from sys.databases")
            }
        }
    }

    private fun addEventsToTable(events: List<ProfilerEvent>) {
        if (isPaused) {
            // Still collecting but not displaying
            LOG.info("Paused - not adding ${events.size} events to display")
            return
        }

        LOG.info("Adding ${events.size} events to table")

        // Store selected row info before updating
        val selectedRow = table.selectedRow
        val selectedEvent = if (selectedRow >= 0) {
            val modelRow = table.convertRowIndexToModel(selectedRow)
            if (modelRow < allEvents.size) allEvents[modelRow] else null
        } else null

        // Store all events
        allEvents.addAll(0, events)  // Add to beginning for descending order

        // Update available event types (databases come from sys.databases)
        for (event in events) {
            availableEventTypes.add(event.name)
        }

        // Update filter lists
        updateFilterLists()

        // Apply filters to show only matching events
        applyFilters()

        // Restore selection if there was one
        if (selectedEvent != null) {
            val newIndex = allEvents.indexOf(selectedEvent)
            if (newIndex >= 0 && newIndex < table.rowCount) {
                table.setRowSelectionInterval(newIndex, newIndex)
            }
        }
    }

    private fun updateFilterLists() {
        // Update filter button labels
        updateDatabaseFilterLabel()
        updateEventTypeFilterLabel()
    }

    private fun applyFilters() {
        // Clear table
        tableModel.rowCount = 0

        // Get selected filters
        val searchText = textSearchField.text.lowercase()

        // Filter events
        val filteredEvents = allEvents.filter { event ->
            // Database filter
            val databaseName = event.values["database_name"]?.toString() ?: ""
            val databaseMatches = selectedDatabases.isEmpty() || selectedDatabases.contains(databaseName)

            // Event type filter
            val eventTypeMatches = selectedEventTypes.isEmpty() || selectedEventTypes.contains(event.name)

            // Text search filter
            val textMatches = if (searchText.isBlank()) {
                true
            } else {
                // Search in all event fields
                event.name.lowercase().contains(searchText) ||
                event.timestamp.lowercase().contains(searchText) ||
                event.values.values.any { it.toString().lowercase().contains(searchText) }
            }

            databaseMatches && eventTypeMatches && textMatches
        }

        // Add filtered events to table
        for (event in filteredEvents) {
            try {
                val row = arrayOf<Any>(
                    event.name,
                    event.values["batch_text"] ?: event.values["statement"] ?: "",
                    event.values["client_app_name"] ?: "",
                    event.values["nt_username"] ?: "",
                    event.values["server_principal_name"] ?: event.values["username"] ?: "",
                    event.values["cpu_time"] ?: "",
                    event.values["logical_reads"] ?: "",
                    event.values["writes"] ?: "",
                    formatDuration(event.values["duration"]),
                    event.values["client_pid"] ?: "",
                    event.values["session_id"] ?: "",
                    formatTimestamp(event.timestamp),
                    event.values["database_name"] ?: ""
                )

                tableModel.addRow(row)
            } catch (e: Exception) {
                LOG.error("Failed to add event to table", e)
            }
        }

        LOG.info("Showing ${filteredEvents.size} of ${allEvents.size} events after filtering")
    }

    private fun formatDuration(duration: Any?): String {
        return when (duration) {
            is Number -> {
                val microseconds = duration.toLong()
                val milliseconds = microseconds / 1000.0
                String.format("%.2f ms", milliseconds)
            }
            is String -> {
                val microseconds = duration.toLongOrNull() ?: return ""
                val milliseconds = microseconds / 1000.0
                String.format("%.2f ms", milliseconds)
            }
            else -> ""
        }
    }

    private fun formatTimestamp(timestamp: String): String {
        return try {
            // XEvent timestamps are in ISO 8601 format
            // Example: 2025-11-07T12:34:56.789Z
            val instant = java.time.Instant.parse(timestamp)
            dateFormat.format(Date.from(instant))
        } catch (e: Exception) {
            timestamp
        }
    }

    private fun loadDataSources() {
        try {
            val dbPsiFacade = DbPsiFacade.getInstance(project)
            val dataSources = dbPsiFacade.dataSources

            // Filter for SQL Server datasources
            val sqlServerSources = dataSources.filter { ds ->
                val driverName = (ds.delegate as? LocalDataSource)?.databaseDriver?.name ?: ""
                driverName.contains("SQL Server", ignoreCase = true) ||
                driverName.contains("SQLServer", ignoreCase = true) ||
                driverName.contains("Microsoft", ignoreCase = true)
            }

            connectionComboBox.removeAllItems()

            if (sqlServerSources.isEmpty()) {
                connectionComboBox.addItem("No SQL Server connections - Connect to a database first")
                startButton.isEnabled = false
            } else {
                // Only show connected datasources
                var hasConnected = false
                sqlServerSources.forEach { ds ->
                    connectionComboBox.addItem(ds.name)
                    hasConnected = true
                }

                if (!hasConnected) {
                    connectionComboBox.addItem("No connected SQL Server databases - Connect first")
                    startButton.isEnabled = false
                } else {
                    startButton.isEnabled = true
                }
            }
        } catch (e: Exception) {
            LOG.error("Failed to load data sources", e)
            connectionComboBox.addItem("Error loading connections")
            startButton.isEnabled = false
        }
    }
}
