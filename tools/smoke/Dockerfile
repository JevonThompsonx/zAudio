# What the Android emulator needs to run without a window.
FROM debian:trixie-slim
RUN apt-get update && apt-get install -y --no-install-recommends libpulse0 libnss3 libx11-6 libx11-xcb1 libxcomposite1 libxcursor1 libxdamage1 libxi6 libxtst6 libxkbfile1 libasound2t64 libgl1 libglu1-mesa libdbus-1-3 ca-certificates && rm -rf /var/lib/apt/lists/*
