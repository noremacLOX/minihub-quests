@echo off
rem Локальный тестовый сервер Bingo Night. Положи рядом server.jar и loader-libs (см. HANDOFF.md, раздел «Тестовый сервер»).
cd /d "%~dp0"
title Bingo Night test server
"%APPDATA%\PrismLauncher\java\java-runtime-epsilon\bin\java.exe" -Xms2G -Xmx4G -Dfabric.gameJarPath=server.jar -cp "loader-libs/fabric-loader-0.19.5.jar;loader-libs/sponge-mixin-0.17.4+mixin.0.8.7.jar;loader-libs/intermediary-26.3.jar;loader-libs/asm-9.10.1.jar;loader-libs/asm-analysis-9.10.1.jar;loader-libs/asm-commons-9.10.1.jar;loader-libs/asm-tree-9.10.1.jar;loader-libs/asm-util-9.10.1.jar" net.fabricmc.loader.impl.launch.knot.KnotServer nogui
pause
