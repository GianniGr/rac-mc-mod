# Rilgar lift carry recovery

A delayed rejection can reuse the vanilla teleport acknowledgement only if the matching teleport sent absolute X, Y, and Z. Relative yaw or pitch does not change this condition. If any position axis was relative, the server sends a fresh absolute correction for the exact retired receipt and waits for its acknowledgement before publishing a lift baseline. A retired receipt cannot correct past a newer or foreign FIFO head.

Separate known issue: a same-dimension respawn can replace the player while the client still holds the old lift watch. That pre-existing watch lifecycle is outside the teleport-baseline fix; it needs separate server/client respawn review before live intake.
