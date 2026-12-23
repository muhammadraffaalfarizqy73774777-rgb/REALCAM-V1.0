# REALCAM V1.0 — LUT source bundle

## Included Kotlin files
Copy these files into:
`app/src/main/java/com/raffa/realcam/`

- `CubeLut.kt` — parses standard 3D `.cube` LUT files.
- `LutLibrary.kt` — manages Natural and imported LUT entries.
- `LutRenderer.kt` — OpenGL ES 3.0 shader renderer using an external OES camera texture and a 3D LUT texture.

## Important integration status
These are source modules, not a finished CameraX integration. `LutRenderer` expects a valid external OES texture ID and an active OpenGL ES 3.0 context. The current REALCAM `MainActivity.kt` still uses CameraX `PreviewView`; it does not yet route CameraX frames through this renderer.

Before enabling this renderer in the app, a CameraX `SurfaceProcessor`/GL input-output pipeline must be implemented and wired to the renderer. The same selected LUT must also be applied to the captured image if the product requirement is that saved photos match the live preview.

## Compatibility
- Uses Android platform OpenGL ES 3.0 APIs (`android.opengl.GLES30`).
- No new Gradle dependency is required for these three source files.
- Device must support OpenGL ES 3.0 for this renderer path.
- The current placeholder preset entries named Cinematic, Vintage and Black & White use the identity LUT until their actual looks are authored. They are labelled as pending to avoid presenting a fake effect.

## Do not replace MainActivity yet
Keep the currently working camera build intact. Add these source files first, then implement and test the CameraX surface pipeline in a separate step.
