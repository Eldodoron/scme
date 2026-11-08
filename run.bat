@echo off
title Spatial Chunk Management Engine (SCME) 2.0.0-beta.1 - NeoForge 1.21.1
color 0B

:: Ensure we run from the scme repository directory
if exist "%~dp0gradlew.bat" (
    cd /d "%~dp0"
) else (
    cd /d "c:\Users\chris\Documents\GitHub\scme"
)

if not exist "gradlew.bat" (
    echo [ERROR] gradlew.bat was not found in "%CD%".
    echo Please ensure the project directory is intact at c:\Users\chris\Documents\GitHub\scme.
    pause
    exit /b 1
)

echo ============================================================================
echo   SPATIAL CHUNK MANAGEMENT ENGINE (SCME) 2.0.0-beta.1 - NEOFORGE 1.21.1
echo   Author: eldodoron
echo   Startup Invariant: 100%% ACTIVE BY DEFAULT (STATELESS RAM LOCKING)
echo ============================================================================
echo.
echo   [ACTIVE DETECTORS, 4 SHAPES ^& IN-WORLD BORDERS - 100%% ON]
echo   +------------------------------------------------------------------------+
echo   ^| 1. 4 Chunking Shapes     : Circle / Square / Diamond / Rectangle (X/Z) ^|
echo   ^| 2. In-World Borders      : Barrier 🚫 / Hex Shield / Ground Line / Pillars^|
echo   ^| 3. Dynamic Proximity     : 5%% Chunk Scale Warning (Min 8m, Zero Lag)  ^|
echo   ^| 4. Thematic Palettes     : Sculk Teal / Copper / Crimson / End Purple  ^|
echo   ^| 5. 3D Anti-Spoiler (X,Y,Z): Piece-accurate entry + 8m Vertical Y Exit  ^|
echo   ^| 6. Main End / DE Chaos   : End [0,0] Circle R=10 ^| Chaos Circle R=14   ^|
echo   +------------------------------------------------------------------------+
echo.
echo   [IN-GAME SHORTCUTS, COMMANDS ^& CONFIGURATION]
echo   +------------------------------------------------------------------------+
echo   ^| Key 'O'                                    : Open SCME Config Screen   ^|
echo   ^| /scme status / /arenalock status           : Inspect 3D bounds ^& shape ^|
echo   ^| /scme shape ^<circle^|square^|diamond^|rect^> [rx] [rz] : Set shape footprint^|
echo   ^| /scme mode ^<boss_only^|always_on_enter^>   : Switch global mode        ^|
echo   ^| /scme mode area ^<id^> ^<mode^>             : Per-structure mode override^|
echo   ^| /scme debug / F3                           : Telemetry ^& Diagnostics   ^|
echo   +------------------------------------------------------------------------+
echo   Snapshots saved to: run\client\scme_debug\
echo.
echo Launching Minecraft 1.21.1 Client (NeoForge + Sodium + Cataclysm)...
call gradlew.bat runClient
if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [ERROR] Minecraft client process exited with error code %ERRORLEVEL%.
)
pause
