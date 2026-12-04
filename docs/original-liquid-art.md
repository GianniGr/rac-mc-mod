# Original liquid art in the 0.4.0 beta

The verified-media art importer exposes the inputs below as optional metadata for NTSC-U v1.00. They are separate from the renderable water strips and do not affect scene bounds, collision, wet/dry state, flooding, or quicksand. An unavailable or incompatible input leaves its metadata absent. PAL layouts are not inferred from NTSC addresses.

| Class | Available through `Rac1LevelArt` | Draw still disabled |
|---|---|---|
| Rilgar 879 (L05 bay) | `rilgarSea`: authored 42 × 35 grid, 30 enabled blocks, fog parameters and authored camera exclusion cuboids. FX 43–58 are 16 stored indexed frames, interpolated to RGB24 at 15 source ticks per frame. All inputs are read on the same verified lease. | The bounded helper audit did not establish the GS consumption order or the active context and `ZBUF.ZMSK` at the first accepted strip. Binding the native material/depth policy requires that evidence. Class 831 masks and class 982 plane logic do not supply the missing bay or sewer art. |
| Aridia 854 (L02) | `aridiaLiquid`: the exact NTSC overlay identifies the update handler and initializer, cull and block draw targets. This establishes controller identity only. | The initializer's `$a0` byte store lacks a verified target; scaled ST source, scalar and destination are not yet proved. The draw's consumed VIF data and independent strip order are still unbound, as are the final material/depth and camera-gate inputs. |

Neither class is enrolled in the renderer. The existing Novalis water pass and the original gameplay liquid profiles are independent of these inputs.
