import type { PoseLandmarker } from '@mediapipe/tasks-vision';
import type { Landmark } from './pose-analysis';

/**
 * The on-device pose model, loaded once and only when the form check opens: the library is its
 * own lazy chunk, and the runtime and model are served by the app (no CDN, works in mainland China).
 */
export interface PoseModel {
  /** The body's 33 landmarks in this video frame, or null when nobody is found. */
  detect(video: HTMLVideoElement, ms: number): Landmark[] | null;
}

let loading: Promise<PoseModel> | null = null;

export function loadPoseModel(): Promise<PoseModel> {
  loading ??= load().catch(e => {
    loading = null; // let the user try again
    throw e;
  });
  return loading;
}

async function load(): Promise<PoseModel> {
  const vision = await import('@mediapipe/tasks-vision');
  const files = await vision.FilesetResolver.forVisionTasks(new URL('assets/mediapipe/wasm', document.baseURI).href);
  const create = (delegate: 'GPU' | 'CPU') =>
    vision.PoseLandmarker.createFromOptions(files, {
      baseOptions: { modelAssetPath: new URL('assets/mediapipe/pose_landmarker_lite.task', document.baseURI).href, delegate },
      runningMode: 'VIDEO',
      numPoses: 1,
      minPoseDetectionConfidence: 0.5,
      minPosePresenceConfidence: 0.5,
      minTrackingConfidence: 0.5,
    });
  let marker: PoseLandmarker;
  try {
    marker = await create('GPU');
  } catch {
    marker = await create('CPU');
  }
  let last = -1;
  return {
    detect(video, ms) {
      // the model wants strictly increasing timestamps
      const t = Math.max(ms, last + 1);
      last = t;
      const result = marker.detectForVideo(video, t);
      return (result.landmarks?.[0] as Landmark[] | undefined) ?? null;
    },
  };
}
