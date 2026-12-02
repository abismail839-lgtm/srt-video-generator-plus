# FlowEdit

An Android app that turns pictures, short clips and a voice-over into a finished story video, made for History Unlocked.
Designed and built by Abulolo.

## What it does
- **Scenes from subtitles:** load your pictures, voice-over and an SRT file; every subtitle becomes one scene.
- **Transitions and sounds:** many transitions, transition sounds and scene sounds; short scenes can be given a plain cut.
- **Effects:** overlay effects per scene, several per picture, with size and position (snow, rain, birds, vignette and more).
- **Pops:** typed text, pictures and arrows that pop into a scene, with movement, sound and exact timing.
- **Audio:** voice boost, background music with fades, automatic ducking under the voice.
- **Preview and test render:** pinned live preview, quick test render of a few scenes.
- **Subtitle studio:** timeline editor with waveform, split / add / delete / undo, gap closing and SRT export.
- **Image splitter:** cuts a sheet of scenes into single pictures.
- **Safety:** autosave, undo, backup and restore of the whole project.

## Building
The app is built by GitHub Actions (`.github/workflows/build.yml`). Push to the repository, open the Actions tab,
download the artifact `HU-Video-Maker-apk`, unzip it and install the APK.

## Code layout (`app/src/main/java/com/abulolo/hu`)
- `VideoExporter.kt` – turns the project into the video file
- `Timeline.kt` – scene timing and transition planning
- `SubtitleReader.kt` – SRT reading
- `gl/` – OpenGL drawing (frames, transitions, effects, pops)
- `audio/` – mixing, sounds, AAC encoding
- `ui/` – screens (editor, subtitle studio, image splitter, settings)
- `MainViewModel.kt`, `ProjectStore.kt`, `SettingsStore.kt` – state and saving

## Version notes
- 6.7 – Code clean-up: new names for all internal classes, new README, videos now save in Movies/FlowEdit.

- 6.8 – New name FlowEdit, new icon, final app id com.abulolo.flowedit.
