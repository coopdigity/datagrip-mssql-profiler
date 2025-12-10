# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

DataGrip SQL Server Profiler Plugin - A JetBrains plugin for real-time SQL Server query profiling using Extended Events (XEvents). Targets DataGrip 2025.2.4+ and supports both on-premises SQL Server and Azure SQL Database.

## Build Commands

```bash
# Build and install (auto-increments version)
./build-and-install.sh

# Manual build (skipping searchable options for speed)
./gradlew buildPlugin -x buildSearchableOptions

# Clean build
./gradlew clean buildPlugin
```

The build script automatically:
1. Increments patch version in `build.gradle.kts`
2. Builds the plugin ZIP
3. Installs to DataGrip Toolbox plugins directory

Built plugin output: `build/distributions/datagrip-sqlserver-profiler-<version>.zip`

## Architecture

```
┌──────────────────────────────────────────────────────────────┐
│  ProfilerToolWindowFactory (UI Layer - Swing)                │
│  - Two-row toolbar: controls + filters                       │
│  - Event table with details panel                            │
│  - Multi-select filter dropdowns                             │
└──────────────────────┬───────────────────────────────────────┘
                       │
┌──────────────────────▼───────────────────────────────────────┐
│  ProfilerService (Orchestration)                             │
│  - Uses DataGrip's RemoteConnection API                      │
│  - Manages session lifecycle                                 │
│  - Detects Azure SQL vs on-premises via SERVERPROPERTY       │
└──────────────────────┬───────────────────────────────────────┘
                       │
┌──────────────────────▼───────────────────────────────────────┐
│  XEventSessionManager          │  EventPoller                │
│  - CREATE/START/STOP/DROP      │  - Polls ring_buffer        │
│  - ON SERVER vs ON DATABASE    │  - Parses XML to events     │
│  - Session templates           │  - 2-second interval        │
└────────────────────────────────┴─────────────────────────────┘
```

### Key Components

- **ProfilerService** (`services/ProfilerService.kt:21`): Project-level service managing profiling lifecycle. Uses reflection to get `RemoteConnection` from DataGrip's connection API.

- **XEventSessionManager** (`xevents/XEventSessionManager.kt:10`): Creates Extended Events sessions with different SQL for Azure (`ON DATABASE`) vs on-premises (`ON SERVER`).

- **EventPoller** (`polling/EventPoller.kt:16`): Scheduled executor polling `sys.dm_xe_session_targets` for ring_buffer XML data.

- **ProfilerEvent** (`models/ProfilerEvent.kt:6`): Data class holding event name, timestamp, and field values map.

- **ProfilerToolWindowFactory** (`toolwindow/ProfilerToolWindowFactory.kt:34`): Swing UI with table, filters, and details panel.

## DataGrip API Usage

Uses IntelliJ Database plugin APIs:
- `DbPsiFacade` - Access configured data sources
- `LocalDataSource` - Get driver info, connection details
- `DatabaseConnectionManager` - Build connection requests
- `RemoteConnection` / `RemoteStatement` - Execute SQL (not standard JDBC)

Connection flow in `ProfilerService.startProfiling()`:
1. Find `LocalDataSource` by name via `DbPsiFacade`
2. Call `connectionManager.build(project, localDataSource).createBlocking()`
3. Extract `RemoteConnection` via reflection on the returned `GuardedRef`

## XEvent Session Configuration

Sessions capture `sql_batch_completed` and `rpc_completed` events with:
- Ring buffer target (1000 events max)
- 4MB memory, 5-second dispatch latency
- System queries filtered out (`is_system = 0`)

Azure SQL differences:
- Uses `ON DATABASE` instead of `ON SERVER`
- Uses `sqlserver.username` instead of `sqlserver.nt_username`
- Uses `MEMORY_PARTITION_MODE = NONE` instead of `PER_CPU`

## Plugin Registration

Defined in `src/main/resources/META-INF/plugin.xml`:
- Tool window: `id="SQL Server Profiler"`, bottom anchor
- Project service: `ProfilerService`
- Depends on: `com.intellij.database` plugin
