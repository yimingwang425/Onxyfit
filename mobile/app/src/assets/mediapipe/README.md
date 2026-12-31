# On-device pose model

`pose_landmarker_lite.task` is Google's MediaPipe Pose Landmarker (lite, float16), Apache-2.0,
from `storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/latest/`
(sha256 `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`).

The runtime (`wasm/`) is copied here at build time from `@mediapipe/tasks-vision` (see
`angular.json`). Both are served by the app itself so the form check works where Google's CDNs are
not reachable, and both load only when someone opens the form check.

Video frames are analysed on the phone and never uploaded or stored.
