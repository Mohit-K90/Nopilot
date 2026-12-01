#!/usr/bin/env bash
# Container health: nginx answers and all three services accept connections.
set -e
curl -fsS http://127.0.0.1:7860/healthz >/dev/null
for p in 8081 8082 8083; do (echo > /dev/tcp/127.0.0.1/$p) 2>/dev/null; done
