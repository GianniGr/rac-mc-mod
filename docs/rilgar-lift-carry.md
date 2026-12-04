# Rilgar lift carry recovery

A delayed rejection can reuse the vanilla teleport acknowledgement only if the matching teleport sent absolute X, Y, and Z. Relative yaw or pitch does not change this condition. If any position axis was relative, the server sends a fresh absolute correction for the exact retired receipt and waits for its acknowledgement before publishing a lift baseline. A retired receipt cannot correct past a newer or foreign FIFO head.

On a same-dimension respawn, the client retires the old lift watch, leaves lift geometry unavailable while it requests a fresh snapshot, and accepts carry only after the replacement watch has a baseline. Live online recovery still needs an owner check.
