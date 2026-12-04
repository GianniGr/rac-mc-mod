# Aridia row 564 in 0.4.0 beta

The NTSC preparation binds L02 row 564, class 651, pvar 588, cylinder 0, the exact 18-vertex/32-face hull, and the reviewed Original baked mesh. It accepts decoded archive data only. The receiver uses the prepared baked mesh by identity and the conveyor caps as a separate mesh. The assembled level movement mesh cannot substitute for either input.

The source treats the hull as kinematic against its own baked shaft. NTSC confirmed sustained lower-stop hull intersections but clearance for an upright center rider in both directions. The baked faces remain solid to riders. Proposals require complete loaded coverage and check native collision, hazards, edited blocks, occupants, and the relative deck collision. First descent requires unambiguous grounded support on row 564; a dock call cannot start the waiting lift. The brake body point has to belong to the same eligible occupant snapshot used for feet height.

## Release blockers

- **Docks:** The four bounded cardinal searches found no reversible path at either stop. Each actual stop needs a dry edge-to-bank witness with source face IDs, supported deck and bank anchors, and continuous upright clearance in both directions. Test the actual edge and nearby upward bank faces, including off-center and diagonal approaches.
- **Cadence:** Motion implements the NTSC reference only. PAL frame-time inputs and their producer/dispatch cadence have not been verified.
- **Publisher:** The frame prepares a `MovingTriangleViews.Surface` with row, generation, and revision, but no provider is attached. Before registration, the owner-thread receiver must bind the two prepared meshes, supply loaded coverage and actor starts, revalidate them with the predecessor revision, and commit carries and the shared view together. Only the accepted state may be persisted.

`AridiaTowerPoseControls` exercises the source-only proposal checks without a world or assets. `WaterworksStoneSupportTest` covers the existing class-701 mesh decode and the stricter complete-hull checks used by row 564.
