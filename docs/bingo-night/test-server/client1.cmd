@echo off
rem Один клиент на проверку: инстанс Prism «Bingo(1)», офлайн-ник Igrok_1, сразу на локальный сервер.
chcp 65001 >nul
start "" "E:\Minecraft\второй лаунчер\PrismLauncher\prismlauncher.exe" --launch "Bingo(1)" --offline Igrok_1 --server 127.0.0.1
