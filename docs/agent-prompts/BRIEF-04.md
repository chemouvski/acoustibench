# BRIEF-04: verified SDK notes and the `:app` plan

Do NOT run shell commands. Do not install or download anything. Use only official sources (developer.picoxr.com, developer.android.com, the Devpost rules); never picospaceprogram.com.

1. Write `docs/sdk-notes.md`: for every PICO Spatial SDK API the design relies on (window containers, spatial audio, hand/controller input, passthrough or simulated spatial mesh, emulator limits), give the exact package, class and function names with the documentation URL where you read them. Mark anything you could not confirm as "not verified" and give a fallback.
2. Create the `:app` module only for code whose APIs you confirmed in step 1, plus plain Jetpack Compose screens for the control panel wired to `:core-state`. Keep every unconfirmed integration behind a small interface with a clearly named stub. Do not invent API names.
3. List exactly what must be installed and downloaded to build and run it on the emulator, in order, with sizes where documented.

Finish with a short summary and the open risks.
