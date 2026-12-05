# Rilgar standing taxi

The standing taxi is enabled by default in single-player and player-hosted worlds with the Original Rilgar district collision profile. Hosts and guests need the same mod build and matching verified local discs. Step onto the parked deck, move toward the center without crouching, and press **Enter** when the prompt appears. Stand or walk on the deck during the ride and step off at either dock. Right-click from shore still starts the seated ride when the decks are clear.

District admission prepares the verified class-998 hull and authored dock records for rails 68 (2→4) and 67 (4→2) from the same local edition as the baked level. The cab follows the existing fitted seated path at the same cadence, with exact standing dock poses at either end. On both verified editions, the generated route cleared 552 outbound and 1,149 return intervals for the hull and the tested upright stance. The raw rails provide the authored docks and direction; they do not supply timing for this fitted path.

The cab holds when the route is obstructed, its chunks are unavailable, or any rider is still acknowledging an accepted frame. The ride uses the actual deck's footing to keep riders aboard in transit. Cab rendering interpolates consecutive accepted frames while collision uses the exact accepted pose. The seated service remains available on dedicated servers.
