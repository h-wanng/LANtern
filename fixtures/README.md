# Test media

Provide locally generated or redistributable fixtures:

| File | Required characteristics | Expected |
| --- | --- | --- |
| `direct-h264-aac.mp4` | MP4, H.264, AAC | Direct |
| `remux-h264-aac.mkv` | Matroska, H.264, AAC | Remux |
| `transcode-test.mkv` | non-H.264 video or non-AAC audio | Transcode |

Media files are ignored by Git to avoid licensing and repository-size problems.

