# LANtern protocol v1

Base URL: `http://{host}:{port}`. All JSON uses camelCase. Except for `GET /api/v1/server` and `POST /api/v1/devices/register`, requests require `Authorization: Bearer {deviceToken}`.

## Discovery

mDNS service type: `_pcmedia._tcp.local.`

TXT keys are limited to `serverId`, `name`, `port`, and `apiVersion`.

## HTTP

- `GET /api/v1/server`
- `POST /api/v1/devices/register`
- `PUT /api/v1/devices/capabilities`
- `GET /api/v1/media?offset=0&limit=100`
- `POST /api/v1/playback/resolve`
- `DELETE /api/v1/playback/sessions/{sessionId}`
- `GET|HEAD /media/v1/items/{mediaId}/stream`
- `GET /media/v1/sessions/{sessionId}/index.m3u8`
- `GET /media/v1/sessions/{sessionId}/{segment}`

Direct streams accept one byte range and return `206`, `Content-Range`, and `Accept-Ranges: bytes`. Multiple ranges are rejected.

The TV uploads a versioned capability snapshot after authorization. Playback resolution normally sends only `capabilityRevision`; the server loads the saved snapshot for the authenticated device. Legacy clients may still include `capabilities` in the resolve request.

Capability-driven automatic selection currently supports Direct, Remux, audio-only transcode (`transcodeAudio`), and full transcode. Playback plans include `contentType` and a machine-readable `reason`.

## WebSocket

`GET /ws/v1/events` uses the same bearer token. Events always contain `type`, `sessionId`, and ISO-8601 `timestamp`. Supported types are `playback.started`, `playback.progress`, `playback.paused`, `playback.ended`, and `playback.error`.

Decoder failures from Direct or Remux may resolve once more with `previousFailure=decoderInit|decoderRuntime`. A failed Transcode is terminal.

