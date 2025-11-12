# DataGrip SQL Server Profiler Plugin

A SQL Server Profiler plugin for DataGrip using Extended Events (XEvents). This plugin provides real-time query profiling capabilities similar to SQL Server Management Studio's profiler and Azure Data Studio's profiler (which is being retired in 2026).

## Features

### Core Profiling
- 🔍 **Real-time SQL Server query profiling** using Extended Events
- 📊 **Capture SQL batches and stored procedures** as they execute
- ⚡ **Display comprehensive event data**: query text, duration, CPU time, reads, writes, row counts
- ☁️ **Support for both on-premises SQL Server and Azure SQL Database**
- 🎯 **Low overhead profiling** using SQL Server's modern Extended Events system
- 🔌 **Uses DataGrip's existing connections** - no separate authentication required

### Advanced Filtering
- 🔎 **Multi-select database filter** with search - filter events by one or more databases
- 📋 **Event type filter** - show only specific event types (batch_completed, rpc_completed, etc.)
- 🔍 **Text search** - search across all event fields in real-time
- 🗂️ **Filter dropdown search** - quickly find databases in long lists (handles 60+ databases easily)

### Modern UI/UX
- 📋 **Two-row toolbar** - clean separation of controls and filters
- ⏸️ **Pause/Resume** - pause display while continuing to collect events
- 📄 **Event details panel** - click any row to see full event details with clickable copy links
- 📋 **Copy functionality**:
  - Copy individual field values with one click
  - Copy entire events as formatted JSON
  - Status feedback with auto-disappearing messages
- 🔄 **Maintains selection** - selected row stays selected when new events arrive
- 📊 **Newest events first** - events sorted in descending order (newest at top)
- 📁 **Export to CSV** - save filtered events to CSV file

### Event Management
- ▶️ **Start/Pause/Stop** controls with visual state indicators
- 🗑️ **Clear events** - remove all events from current view
- 🎯 **Auto-populated database list** - queries `sys.databases` on profiling start
- 📊 **Persistent selection** - selected event remains visible as new events arrive

## Development Status

✅ **Production Ready** - Current version: 1.0.32

All core features implemented and tested with DataGrip 2025.2.4.

## Requirements

### For Development
- IntelliJ IDEA Ultimate 2025.2+ (for plugin development)
- JDK 17 or higher
- Gradle 8.0+ (handled by wrapper)
- DataGrip 2025.2.4+

### For Usage
- DataGrip 2025.2.4 or higher
- SQL Server 2012+ or Azure SQL Database
- Database permissions:
  - `ALTER ANY EVENT SESSION` and `VIEW SERVER STATE` (on-premises)
  - `ALTER ANY DATABASE EVENT SESSION` and `VIEW DATABASE STATE` (Azure SQL)

## Building the Plugin

### Automated Build and Install

The included build script will automatically increment the version, build the plugin, and install it to DataGrip:

```bash
# Make script executable (first time only)
chmod +x build-and-install.sh

# Build and install
./build-and-install.sh
```

The script will:
1. Auto-detect your project directory (uses script location)
2. Auto-detect your DataGrip Toolbox installation
3. Increment the patch version in `build.gradle.kts`
4. Build the plugin (skipping searchable options for speed)
5. Extract and install to DataGrip plugins directory
6. Verify installation

### Manual Build

```bash
# Build the plugin
./gradlew buildPlugin -x buildSearchableOptions

# The built plugin will be in build/distributions/
```

## Installation

### From Build Script (Recommended)
1. Clone this repository
2. Run `./build-and-install.sh`
3. Restart DataGrip
4. The plugin is ready to use!

### Manual Installation
1. Build the plugin using `./gradlew buildPlugin`
2. In DataGrip, go to **Settings → Plugins → ⚙️ → Install Plugin from Disk**
3. Select the ZIP file from `build/distributions/`
4. Restart DataGrip

### From JetBrains Marketplace
*(Coming soon once plugin is published)*

## Usage

### Getting Started

1. **Connect to SQL Server** in DataGrip (connect to your database first)
2. Open the **SQL Server Profiler** tool window:
   - **View → Tool Windows → SQL Server Profiler**, or
   - Find it in the tool window bar
3. Select your connection from the dropdown
4. Click **Start** to begin profiling
5. Execute queries in your database
6. View captured events in real-time

### Filtering Events

**Text Search:**
- Type in the text search field to filter events across all columns

**Database Filter:**
1. Click **"Databases: All"** dropdown
2. Use the filter field to search database names (great for 60+ databases!)
3. Check/uncheck databases to show/hide their events
4. Use **Select All** / **Deselect All** on filtered results
5. Click outside dropdown to close

**Event Type Filter:**
1. Click **"Event Types: All"** dropdown
2. Select which event types to display
3. Works the same as database filter

### Working with Events

**View Event Details:**
- Click any row in the event table
- Details panel appears on the right
- All event fields shown with clickable links

**Copy Event Data:**
- Click any value in the details panel to copy it
- Status message shows what was copied
- Click **"Copy as JSON"** to copy entire event

**Hide Details Panel:**
- Click the **✕** button, or
- Click outside the selected row

**Pause Collection:**
- Click **Pause** to freeze the display
- Events continue to be collected but not displayed
- Click **Resume** to show new events again

**Export Data:**
- Click **Export CSV** to save filtered events
- Choose filename and location
- Exports only currently visible (filtered) rows

### Controls

**Toolbar Row 1:**
- **Connection** - Select SQL Server connection
- **Start** - Begin profiling session
- **Pause/Resume** - Pause display while continuing to collect
- **Stop** - End profiling session and cleanup
- **Clear** - Remove all events from display
- **Export CSV** - Save filtered events to file

**Toolbar Row 2:**
- **Text Search** - Search across all event fields
- **Databases** - Multi-select database filter with search
- **Event Types** - Multi-select event type filter

## Architecture

This plugin uses DataGrip's Remote* API to interact with SQL Server:

```
┌─────────────────────────────────────┐
│  UI Layer (Kotlin/Swing)            │
│  - Tool Window with split pane      │
│  - Event table + details panel      │
│  - Filter dropdowns with search     │
│  - Two-row toolbar                  │
└──────────────┬──────────────────────┘
               │
┌──────────────▼──────────────────────┐
│  Service Layer (Kotlin)              │
│  - ProfilerService                   │
│  - XEventSessionManager              │
│  - EventPoller                       │
│  - Uses RemoteConnection API         │
└──────────────┬──────────────────────┘
               │
┌──────────────▼──────────────────────┐
│  SQL Server                          │
│  - Extended Events sessions          │
│  - ring_buffer target (max 1000)     │
│  - sys.dm_xe_session_targets         │
│  - sys.databases (for filter list)   │
└─────────────────────────────────────┘
```

### Key Technologies

- **DataGrip Remote* API**: Uses `RemoteConnection`, `RemoteStatement`, etc. for database access
- **Extended Events**: SQL Server's modern profiling infrastructure
- **Ring Buffer**: In-memory event storage with 1000 event limit
- **XML Parsing**: Parses XEvent XML data into structured events
- **Swing UI**: Native IntelliJ Platform UI components

## How It Works

1. **Session Creation**:
   - Creates an XEvent session on SQL Server
   - Captures `sql_batch_completed` and `rpc_completed` events
   - Stores in `ring_buffer` target (1000 event max)
   - Detects Azure SQL vs on-premises and uses appropriate syntax

2. **Database Discovery**:
   - Queries `sys.databases` to get all available databases
   - Populates database filter dropdown immediately
   - No need to wait for events to see database list

3. **Event Capture**:
   - Events stored in ring buffer (in-memory, circular)
   - Captures query text, duration, CPU, reads, writes, session info
   - Filters out system queries automatically

4. **Polling**:
   - Polls `sys.dm_xe_session_targets` every 2 seconds
   - Retrieves XML event data from ring buffer
   - Continues polling even when paused (just doesn't display)

5. **Parsing**:
   - XML event data parsed into structured `ProfilerEvent` objects
   - Extracts event name, timestamp, and all field values

6. **Display**:
   - Events shown in table (newest first)
   - Real-time filtering applied
   - Selected row maintained across refreshes
   - Details panel shows full event data

## Project Structure

```
src/main/kotlin/com/github/sqlserverprofiler/
├── models/
│   └── ProfilerEvent.kt              # Event data model
├── services/
│   └── ProfilerService.kt            # Main orchestration service
├── xevents/
│   └── XEventSessionManager.kt       # XEvent session CRUD operations
├── polling/
│   └── EventPoller.kt                # Event polling and XML parsing
└── toolwindow/
    └── ProfilerToolWindowFactory.kt  # UI components and filtering
```

## Configuration

### XEvent Session Settings

The plugin creates sessions with these settings:
- **MAX_MEMORY**: 4096 KB
- **EVENT_RETENTION_MODE**: ALLOW_SINGLE_EVENT_LOSS
- **MAX_DISPATCH_LATENCY**: 5 seconds
- **MEMORY_PARTITION_MODE**: PER_CPU (on-premises) / NONE (Azure)
- **TRACK_CAUSALITY**: ON
- **STARTUP_STATE**: OFF

### Polling Interval

Events are polled every 2 seconds. This can be adjusted in `ProfilerService.kt`:

```kotlin
eventPoller!!.start(intervalSeconds = 2)
```

## Troubleshooting

### Plugin Not Showing Events

1. **Check Permissions**: User needs `ALTER ANY EVENT SESSION` and `VIEW SERVER STATE`
2. **Verify Connection**: Ensure you're connected to the database in DataGrip first
3. **Check Filters**: Make sure databases and event types are selected
4. **Verify Activity**: Run queries on the monitored database

### XEvent Session Creation Fails

- **Permissions**: `ALTER ANY EVENT SESSION` required
- **Azure SQL**: Automatically detected and uses database-scoped sessions
- **Session Name Conflict**: Stop profiling and start again (uses timestamp in name)

### No Databases in Filter

- Session may still be starting - wait a few seconds
- Check logs for errors querying `sys.databases`
- Verify `VIEW SERVER STATE` permission

### Details Panel Not Showing

- Make sure a row is selected in the table
- Details panel is hidden by default - click a row to show it
- Click **✕** to hide details panel

## Version History

- **1.0.32** (Current) - Added filter search in dropdowns, improved close button
- **1.0.31** - Added scrollable filter dropdowns, pause button, maintain selection, wrap text
- **1.0.30** - Added sys.databases query, closable details panel
- **1.0.28** - Adjusted field widths, improved spacing
- **1.0.25** - Added filters to toolbar, side panel for details, copy functionality
- **1.0.22** - Fixed XEvent session SQL syntax
- **1.0.20** - Major refactor to use RemoteConnection API
- **1.0.11** - Updated for DataGrip 2025.2.4 compatibility
- **1.0.0** - Initial release

## Roadmap

- [x] Project setup and basic structure
- [x] Tool window UI with two-row toolbar
- [x] XEvent session management
- [x] Event polling and XML parsing
- [x] Display events in table
- [x] Multi-select filter with search functionality
- [x] Event details panel with copy
- [x] Export to CSV
- [x] Pause/Resume functionality
- [ ] Custom session templates
- [ ] Saved filter configurations
- [ ] Event aggregation and statistics
- [ ] Publish to JetBrains Marketplace

## Contributing

Contributions are welcome! Please feel free to submit a Pull Request.

## References

- [IntelliJ Platform Plugin SDK](https://plugins.jetbrains.com/docs/intellij/)
- [SQL Server Extended Events](https://learn.microsoft.com/en-us/sql/relational-databases/extended-events/)
- [DataGrip Database Tools API](https://plugins.jetbrains.com/docs/intellij/database.html)

## License

GPLv3 License - See LICENSE file for details

## Acknowledgments

- Inspired by Azure Data Studio's profiler (being retired in 2026)
- Built on SQL Server Extended Events technology
- Uses DataGrip's Remote* API for database connectivity
- Similar in functionality to the [VS Code SQL Server Profiler extension](https://github.com/coopdigity/vscode-mssql-profiler)

## Support

For issues, questions, or feature requests, please open an issue on GitHub.
