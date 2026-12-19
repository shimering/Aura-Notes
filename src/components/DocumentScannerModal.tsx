import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Camera,
  Check,
  Crop,
  Download,
  ImagePlus,
  Maximize2,
  RotateCw,
  ScanLine,
  Share2,
  Upload,
  X,
} from 'lucide-react';
import {
  canvasToImageFile,
  defaultDocumentQuad,
  detectDocumentQuad,
  orderQuadCorners,
  type Point,
  type Quad,
  type ScanFilter,
  warpDocument,
} from '../utils/documentScanner';
import { saveImageFile, shareImageFile } from '../utils/imageExport';

type ScannerStep = 'capture' | 'crop' | 'preview';

const FILTER_OPTIONS: { id: ScanFilter; label: string }[] = [
  { id: 'document', label: 'Document' },
  { id: 'original', label: 'Original' },
  { id: 'grayscale', label: 'Grayscale' },
  { id: 'bw', label: 'B&W' },
];

const CORNER_LABELS = ['Top left corner', 'Top right corner', 'Bottom right corner', 'Bottom left corner'] as const;

export interface DocumentScannerModalProps {
  open: boolean;
  onClose: () => void;
  onInsert: (file: File) => void | Promise<void>;
}

function rotateCanvas90CW(source: HTMLCanvasElement): HTMLCanvasElement {
  const next = document.createElement('canvas');
  next.width = source.height;
  next.height = source.width;
  const ctx = next.getContext('2d');
  if (!ctx) return source;
  ctx.translate(next.width, 0);
  ctx.rotate(Math.PI / 2);
  ctx.drawImage(source, 0, 0);
  return next;
}

function rotateQuad90CW(quad: Quad, oldHeight: number): Quad {
  const rotated = quad.map((pt) => ({ x: oldHeight - pt.y, y: pt.x }));
  return orderQuadCorners(rotated);
}

export const DocumentScannerModal: React.FC<DocumentScannerModalProps> = ({
  open,
  onClose,
  onInsert,
}) => {
  const [step, setStep] = useState<ScannerStep>('capture');
  const [cameraError, setCameraError] = useState('');
  const [cameraReady, setCameraReady] = useState(false);
  const [liveQuad, setLiveQuad] = useState<Quad | null>(null);
  const [liveSize, setLiveSize] = useState<{ width: number; height: number }>({ width: 0, height: 0 });
  const [liveDetected, setLiveDetected] = useState(false);

  const [sourceSize, setSourceSize] = useState<{ width: number; height: number }>({ width: 0, height: 0 });
  const [quad, setQuad] = useState<Quad | null>(null);
  const [edgeDetected, setEdgeDetected] = useState(false);
  const [filter, setFilter] = useState<ScanFilter>('document');
  const [statusMessage, setStatusMessage] = useState('');
  const [errorMessage, setErrorMessage] = useState('');
  const [busy, setBusy] = useState(false);

  const videoRef = useRef<HTMLVideoElement>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const analysisCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const sourceCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const cropDisplayCanvasRef = useRef<HTMLCanvasElement>(null);
  const previewCanvasRef = useRef<HTMLCanvasElement>(null);
  const cropSvgRef = useRef<SVGSVGElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const cameraFileInputRef = useRef<HTMLInputElement>(null);
  const draggingCornerRef = useRef<number | null>(null);
  const baseNameRef = useRef<string>('scanned-document');
  const statusTimerRef = useRef<number | null>(null);
  const liveQuadRef = useRef<Quad | null>(null);
  const missedFramesRef = useRef(0);

  const showStatus = useCallback((msg: string) => {
    setStatusMessage(msg);
    if (statusTimerRef.current) window.clearTimeout(statusTimerRef.current);
    statusTimerRef.current = window.setTimeout(() => setStatusMessage(''), 2600);
  }, []);

  const stopCamera = useCallback(() => {
    const stream = streamRef.current;
    if (stream) {
      stream.getTracks().forEach((track) => track.stop());
      streamRef.current = null;
    }
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
    setCameraReady(false);
    liveQuadRef.current = null;
    missedFramesRef.current = 0;
    setLiveQuad(null);
    setLiveDetected(false);
  }, []);

  const handleClose = useCallback(() => {
    stopCamera();
    onClose();
  }, [onClose, stopCamera]);

  // Reset modal state whenever opened; stop camera whenever closed.
  useEffect(() => {
    if (!open) {
      stopCamera();
      if (statusTimerRef.current) window.clearTimeout(statusTimerRef.current);
      return;
    }
    setStep('capture');
    setCameraError('');
    setErrorMessage('');
    setStatusMessage('');
    setFilter('document');
    setBusy(false);
    setQuad(null);
    setSourceSize({ width: 0, height: 0 });
    sourceCanvasRef.current = null;
    baseNameRef.current = `scan-${new Date().toISOString().slice(0, 19).replace(/[:T]/g, '-')}`;
  }, [open, stopCamera]);

  // Escape closes the modal cleanly.
  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        handleClose();
      }
    };
    window.addEventListener('keydown', onKeyDown, true);
    return () => window.removeEventListener('keydown', onKeyDown, true);
  }, [open, handleClose]);

  // Start / stop live camera when in capture step.
  useEffect(() => {
    if (!open || step !== 'capture') {
      stopCamera();
      return;
    }
    let cancelled = false;
    setCameraError('');
    setCameraReady(false);

    if (!navigator.mediaDevices?.getUserMedia) {
      setCameraError('Live camera preview is unavailable on this browser. Take or choose a photo instead.');
      return;
    }

    navigator.mediaDevices
      .getUserMedia({
        video: {
          facingMode: { ideal: 'environment' },
          width: { ideal: 3840 },
          height: { ideal: 2160 },
        },
        audio: false,
      })
      .then((stream) => {
        if (cancelled) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }
        streamRef.current = stream;
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          void videoRef.current.play().catch(() => undefined);
        }
        setCameraReady(true);
      })
      .catch(() => {
        if (!cancelled) {
          setCameraError('Camera access was blocked or unavailable. Use Take photo or Choose photo below.');
        }
      });

    return () => {
      cancelled = true;
      stopCamera();
    };
  }, [open, step, stopCamera]);

  // Throttled live edge detection overlay (~250ms) during camera preview.
  useEffect(() => {
    if (!open || step !== 'capture' || !cameraReady) return;
    if (!analysisCanvasRef.current) {
      analysisCanvasRef.current = document.createElement('canvas');
    }

    const timer = window.setInterval(() => {
      const video = videoRef.current;
      const canvas = analysisCanvasRef.current;
      if (!video || !canvas || video.readyState < 2 || !video.videoWidth || !video.videoHeight) return;

      const scale = 320 / Math.max(video.videoWidth, video.videoHeight);
      const w = Math.max(16, Math.round(video.videoWidth * scale));
      const h = Math.max(16, Math.round(video.videoHeight * scale));
      canvas.width = w;
      canvas.height = h;
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      if (!ctx) return;
      ctx.drawImage(video, 0, 0, w, h);
      const result = detectDocumentQuad(ctx.getImageData(0, 0, w, h));
      setLiveSize({ width: w, height: h });
      if (result.detected) {
        missedFramesRef.current = 0;
        const prev = liveQuadRef.current;
        const alpha = 0.45;
        const next: Quad = prev
          ? (result.quad.map((pt, i) => ({
              x: prev[i].x + (pt.x - prev[i].x) * alpha,
              y: prev[i].y + (pt.y - prev[i].y) * alpha,
            })) as Quad)
          : result.quad;
        liveQuadRef.current = next;
        setLiveQuad(next);
        setLiveDetected(true);
      } else {
        missedFramesRef.current += 1;
        if (missedFramesRef.current > 2) {
          liveQuadRef.current = null;
          setLiveQuad(null);
          setLiveDetected(false);
        }
      }
    }, 250);

    return () => window.clearInterval(timer);
  }, [open, step, cameraReady]);

  const loadCanvasIntoCrop = useCallback((canvas: HTMLCanvasElement, nameBase?: string) => {
    sourceCanvasRef.current = canvas;
    if (nameBase) baseNameRef.current = nameBase;
    setSourceSize({ width: canvas.width, height: canvas.height });
    setErrorMessage('');

    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (ctx) {
      const data = ctx.getImageData(0, 0, canvas.width, canvas.height);
      const detection = detectDocumentQuad(data);
      setQuad(detection.quad);
      setEdgeDetected(detection.detected);
    } else {
      setQuad(defaultDocumentQuad(canvas.width, canvas.height));
      setEdgeDetected(false);
    }
    stopCamera();
    setStep('crop');
  }, [stopCamera]);

  const captureFromVideo = useCallback(() => {
    const video = videoRef.current;
    if (!video || !video.videoWidth || !video.videoHeight) return;
    const canvas = document.createElement('canvas');
    canvas.width = video.videoWidth;
    canvas.height = video.videoHeight;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
    loadCanvasIntoCrop(canvas);
  }, [loadCanvasIntoCrop]);

  const handlePickedFile = useCallback(async (file: File) => {
    setErrorMessage('');
    try {
      const url = URL.createObjectURL(file);
      try {
        const img = new Image();
        img.decoding = 'async';
        await new Promise<void>((resolve, reject) => {
          img.onload = () => resolve();
          img.onerror = () => reject(new Error('Could not open the selected image.'));
          img.src = url;
        });
        const w = img.naturalWidth || img.width;
        const h = img.naturalHeight || img.height;
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        if (!ctx) throw new Error('Could not process the selected image.');
        ctx.drawImage(img, 0, 0, w, h);
        const base = file.name.replace(/\.[a-z0-9]+$/i, '') || 'scanned-document';
        loadCanvasIntoCrop(canvas, `${base}-scan`);
      } finally {
        URL.revokeObjectURL(url);
      }
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : 'Could not open the selected image.');
    }
  }, [loadCanvasIntoCrop]);

  // Paint source canvas onto the visible crop canvas whenever we enter crop or rotate.
  useEffect(() => {
    if (step !== 'crop') return;
    const src = sourceCanvasRef.current;
    const dst = cropDisplayCanvasRef.current;
    if (!src || !dst) return;
    dst.width = src.width;
    dst.height = src.height;
    const ctx = dst.getContext('2d');
    if (ctx) {
      ctx.clearRect(0, 0, dst.width, dst.height);
      ctx.drawImage(src, 0, 0);
    }
  }, [step, sourceSize]);

  // Render the perspective-corrected preview whenever entering preview or switching filter.
  useEffect(() => {
    if (step !== 'preview') return;
    const src = sourceCanvasRef.current;
    const dst = previewCanvasRef.current;
    if (!src || !dst || !quad) return;
    setErrorMessage('');
    try {
      const warped = warpDocument(src, src.width, src.height, quad, filter);
      dst.width = warped.width;
      dst.height = warped.height;
      const ctx = dst.getContext('2d');
      if (ctx) {
        ctx.clearRect(0, 0, dst.width, dst.height);
        ctx.drawImage(warped, 0, 0);
      }
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : 'Could not crop the document.');
    }
  }, [step, quad, filter]);

  const handleAutoDetect = () => {
    const src = sourceCanvasRef.current;
    if (!src) return;
    const ctx = src.getContext('2d', { willReadFrequently: true });
    if (!ctx) return;
    const result = detectDocumentQuad(ctx.getImageData(0, 0, src.width, src.height));
    setQuad(result.quad);
    setEdgeDetected(result.detected);
    showStatus(result.detected ? 'Edges detected.' : 'No clear edges found — adjust corners manually.');
  };

  const handleFullFrame = () => {
    if (!sourceSize.width || !sourceSize.height) return;
    setQuad([
      { x: 0, y: 0 },
      { x: sourceSize.width, y: 0 },
      { x: sourceSize.width, y: sourceSize.height },
      { x: 0, y: sourceSize.height },
    ]);
    setEdgeDetected(false);
  };

  const handleRotate = () => {
    const src = sourceCanvasRef.current;
    if (!src || !quad) return;
    const oldHeight = src.height;
    const rotated = rotateCanvas90CW(src);
    sourceCanvasRef.current = rotated;
    setSourceSize({ width: rotated.width, height: rotated.height });
    setQuad(rotateQuad90CW(quad, oldHeight));
  };

  const clientToSourcePoint = (clientX: number, clientY: number): Point | null => {
    const svg = cropSvgRef.current;
    if (!svg || !sourceSize.width || !sourceSize.height) return null;
    const rect = svg.getBoundingClientRect();
    if (!rect.width || !rect.height) return null;
    const x = ((clientX - rect.left) / rect.width) * sourceSize.width;
    const y = ((clientY - rect.top) / rect.height) * sourceSize.height;
    return {
      x: Math.max(0, Math.min(sourceSize.width, Math.round(x))),
      y: Math.max(0, Math.min(sourceSize.height, Math.round(y))),
    };
  };

  const handleCornerPointerDown = (index: number, event: React.PointerEvent<SVGGElement>) => {
    event.preventDefault();
    event.stopPropagation();
    draggingCornerRef.current = index;
    event.currentTarget.setPointerCapture?.(event.pointerId);
  };

  const handleCornerPointerMove = (event: React.PointerEvent<SVGGElement>) => {
    const index = draggingCornerRef.current;
    if (index === null || !quad) return;
    event.preventDefault();
    const pt = clientToSourcePoint(event.clientX, event.clientY);
    if (!pt) return;
    setQuad((current) => {
      if (!current) return current;
      const next: Quad = [...current] as Quad;
      next[index] = pt;
      return next;
    });
  };

  const handleCornerPointerUp = (event: React.PointerEvent<SVGGElement>) => {
    if (draggingCornerRef.current === null) return;
    draggingCornerRef.current = null;
    event.currentTarget.releasePointerCapture?.(event.pointerId);
    setQuad((current) => {
      if (!current) return current;
      try {
        return orderQuadCorners(current);
      } catch {
        return current;
      }
    });
  };

  const exportPreviewFile = async (): Promise<File> => {
    const canvas = previewCanvasRef.current;
    if (!canvas || !canvas.width || !canvas.height) {
      throw new Error('No scanned image ready yet.');
    }
    const mimeType = filter === 'bw' ? 'image/png' : 'image/jpeg';
    return canvasToImageFile(canvas, baseNameRef.current, mimeType, 0.92);
  };

  const handleSave = async () => {
    if (busy) return;
    setBusy(true);
    setErrorMessage('');
    try {
      const file = await exportPreviewFile();
      saveImageFile(file);
      showStatus('Image saved.');
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : 'Could not save the image.');
    } finally {
      setBusy(false);
    }
  };

  const handleShare = async () => {
    if (busy) return;
    setBusy(true);
    setErrorMessage('');
    try {
      const file = await exportPreviewFile();
      const outcome = await shareImageFile(file, 'Scanned document');
      if (outcome === 'shared') showStatus('Image shared.');
      else if (outcome === 'downloaded') showStatus('Share unavailable — image saved instead.');
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : 'Could not share the image.');
    } finally {
      setBusy(false);
    }
  };

  const handleInsert = async () => {
    if (busy) return;
    setBusy(true);
    setErrorMessage('');
    try {
      const file = await exportPreviewFile();
      await onInsert(file);
      handleClose();
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : 'Could not insert the scanned image.');
    } finally {
      setBusy(false);
    }
  };

  if (!open) return null;

  const polygonPoints = quad ? quad.map((p) => `${p.x},${p.y}`).join(' ') : '';
  const livePolygonPoints = liveQuad ? liveQuad.map((p) => `${p.x},${p.y}`).join(' ') : '';
  const handleRadius = sourceSize.width && sourceSize.height
    ? Math.max(18, Math.round(Math.max(sourceSize.width, sourceSize.height) * 0.022))
    : 24;
  const hitRadius = handleRadius * 2.2;
  const strokeWidth = sourceSize.width && sourceSize.height
    ? Math.max(2, Math.round(Math.max(sourceSize.width, sourceSize.height) * 0.004))
    : 3;

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Document scanner"
      className="fixed inset-0 z-[100] flex flex-col bg-neutral-950 text-white"
      style={{
        height: 'var(--app-height, 100dvh)',
        paddingTop: 'env(safe-area-inset-top)',
        paddingBottom: 'env(safe-area-inset-bottom)',
        paddingLeft: 'env(safe-area-inset-left)',
        paddingRight: 'env(safe-area-inset-right)',
      }}
    >
      {/* Header */}
      <header className="flex shrink-0 items-center justify-between gap-2 border-b border-white/10 bg-neutral-950/90 px-3 py-2 backdrop-blur-md">
        <div className="flex items-center gap-2">
          <ScanLine size={20} className="text-violet-400" aria-hidden="true" />
          <h2 className="text-base font-semibold tracking-tight">
            {step === 'capture' ? 'Scan document' : step === 'crop' ? 'Adjust edges' : 'Preview scan'}
          </h2>
        </div>
        <button
          type="button"
          aria-label="Close document scanner"
          onClick={handleClose}
          className="grid h-11 w-11 shrink-0 place-items-center rounded-xl text-white/85 transition-colors hover:bg-white/10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
        >
          <X size={20} aria-hidden="true" />
        </button>
      </header>

      {/* Main viewport */}
      <div className="relative flex min-h-0 flex-1 items-center justify-center overflow-hidden p-3 sm:p-5">
        {step === 'capture' && (
          cameraError ? (
            <div className="flex max-w-sm flex-col items-center gap-4 rounded-2xl border border-white/10 bg-neutral-900 p-6 text-center">
              <div className="grid h-14 w-14 place-items-center rounded-2xl bg-violet-500/20 text-violet-300">
                <Camera size={28} aria-hidden="true" />
              </div>
              <p className="text-sm text-white/80">{cameraError}</p>
              <div className="flex w-full flex-col gap-2.5 sm:flex-row">
                <button
                  type="button"
                  onClick={() => cameraFileInputRef.current?.click()}
                  className="flex min-h-[44px] flex-1 items-center justify-center gap-2 rounded-xl bg-violet-600 px-4 text-sm font-semibold text-white hover:bg-violet-500 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-300"
                >
                  <Camera size={18} aria-hidden="true" /> Take photo
                </button>
                <button
                  type="button"
                  onClick={() => fileInputRef.current?.click()}
                  className="flex min-h-[44px] flex-1 items-center justify-center gap-2 rounded-xl bg-white/10 px-4 text-sm font-semibold text-white hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-300"
                >
                  <Upload size={18} aria-hidden="true" /> Choose photo
                </button>
              </div>
            </div>
          ) : (
            <div className="relative flex h-full w-full items-center justify-center">
              <video
                ref={videoRef}
                autoPlay
                playsInline
                muted
                className="h-full w-full rounded-xl bg-black object-contain"
              />
              {liveQuad && liveSize.width > 0 && liveSize.height > 0 && (
                <svg
                  viewBox={`0 0 ${liveSize.width} ${liveSize.height}`}
                  preserveAspectRatio="xMidYMid meet"
                  aria-hidden="true"
                  className="pointer-events-none absolute inset-0 h-full w-full"
                >
                  <polygon
                    points={livePolygonPoints}
                    fill="rgba(124, 58, 237, 0.16)"
                    stroke="#a78bfa"
                    strokeWidth={3}
                    strokeLinejoin="round"
                  />
                </svg>
              )}
              <div className="pointer-events-none absolute bottom-3 left-1/2 -translate-x-1/2 rounded-full bg-black/70 px-3.5 py-1.5 text-xs font-medium text-white/90 backdrop-blur-sm">
                {liveDetected ? 'Document detected — tap capture' : 'Point camera at a document'}
              </div>
            </div>
          )
        )}

        {step === 'crop' && sourceSize.width > 0 && sourceSize.height > 0 && (
          <div className="relative flex h-full w-full items-center justify-center">
            <div
              className="relative max-h-full max-w-full"
              style={{ aspectRatio: `${sourceSize.width} / ${sourceSize.height}` }}
            >
              <canvas
                ref={cropDisplayCanvasRef}
                className="block h-full w-full rounded-lg bg-black"
              />
              {quad && (
                <svg
                  ref={cropSvgRef}
                  viewBox={`0 0 ${sourceSize.width} ${sourceSize.height}`}
                  className="absolute inset-0 h-full w-full touch-none select-none"
                >
                  <defs>
                    <mask id="scanner-crop-mask">
                      <rect x="0" y="0" width={sourceSize.width} height={sourceSize.height} fill="white" />
                      <polygon points={polygonPoints} fill="black" />
                    </mask>
                  </defs>
                  <rect
                    x="0"
                    y="0"
                    width={sourceSize.width}
                    height={sourceSize.height}
                    fill="rgba(0, 0, 0, 0.45)"
                    mask="url(#scanner-crop-mask)"
                  />
                  <polygon
                    points={polygonPoints}
                    fill="none"
                    stroke="#a78bfa"
                    strokeWidth={strokeWidth}
                    strokeLinejoin="round"
                  />
                  {quad.map((pt, index) => (
                    <g
                      key={index}
                      role="slider"
                      tabIndex={0}
                      aria-label={CORNER_LABELS[index]}
                      aria-valuemin={0}
                      aria-valuemax={sourceSize.width}
                      aria-valuenow={pt.x}
                      className="cursor-grab active:cursor-grabbing focus:outline-none"
                      style={{ touchAction: 'none' }}
                      onPointerDown={(e) => handleCornerPointerDown(index, e)}
                      onPointerMove={handleCornerPointerMove}
                      onPointerUp={handleCornerPointerUp}
                      onPointerCancel={handleCornerPointerUp}
                    >
                      <circle cx={pt.x} cy={pt.y} r={hitRadius} fill="transparent" />
                      <circle
                        cx={pt.x}
                        cy={pt.y}
                        r={handleRadius}
                        fill="#ffffff"
                        stroke="#7c3aed"
                        strokeWidth={strokeWidth * 1.4}
                      />
                    </g>
                  ))}
                </svg>
              )}
            </div>
            <div className="pointer-events-none absolute top-2 left-1/2 -translate-x-1/2 rounded-full bg-black/70 px-3.5 py-1 text-xs font-medium text-white/90 backdrop-blur-sm">
              {edgeDetected ? 'Edges auto-detected — drag corners to refine' : 'Drag corners to outline the document'}
            </div>
          </div>
        )}

        {step === 'preview' && (
          <canvas
            ref={previewCanvasRef}
            className="max-h-full max-w-full rounded-lg bg-white object-contain shadow-2xl"
          />
        )}
      </div>

      {/* Inline status / error messages */}
      {(errorMessage || statusMessage) && (
        <div
          role={errorMessage ? 'alert' : 'status'}
          className={`shrink-0 px-4 py-1.5 text-center text-sm font-medium ${
            errorMessage ? 'bg-rose-500/20 text-rose-200' : 'bg-violet-500/20 text-violet-200'
          }`}
        >
          {errorMessage || statusMessage}
        </div>
      )}

      {/* Footer controls */}
      <footer className="shrink-0 border-t border-white/10 bg-neutral-950/90 px-3 py-3 backdrop-blur-md">
        {step === 'capture' && (
          <div className="mx-auto flex max-w-lg items-center justify-between gap-3">
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="flex min-h-[44px] items-center gap-2 rounded-xl bg-white/10 px-4 text-sm font-medium text-white hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              <Upload size={18} aria-hidden="true" /> Choose photo
            </button>
            <button
              type="button"
              aria-label="Capture document"
              disabled={!cameraReady}
              onClick={captureFromVideo}
              className="grid h-16 w-16 shrink-0 place-items-center rounded-full border-4 border-white bg-white/20 transition-transform active:scale-95 disabled:opacity-40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 focus-visible:ring-offset-2 focus-visible:ring-offset-neutral-950"
            >
              <span className="block h-12 w-12 rounded-full bg-white" aria-hidden="true" />
            </button>
            <button
              type="button"
              onClick={() => cameraFileInputRef.current?.click()}
              className="flex min-h-[44px] items-center gap-2 rounded-xl bg-white/10 px-4 text-sm font-medium text-white hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              <Camera size={18} aria-hidden="true" /> Camera app
            </button>
          </div>
        )}

        {step === 'crop' && (
          <div className="mx-auto flex max-w-2xl flex-wrap items-center justify-between gap-2">
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={handleAutoDetect}
                className="flex min-h-[44px] items-center gap-1.5 rounded-xl bg-white/10 px-3 text-sm font-medium hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
              >
                <ScanLine size={16} aria-hidden="true" /> Auto-detect
              </button>
              <button
                type="button"
                onClick={handleFullFrame}
                className="flex min-h-[44px] items-center gap-1.5 rounded-xl bg-white/10 px-3 text-sm font-medium hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
              >
                <Maximize2 size={16} aria-hidden="true" /> Full frame
              </button>
              <button
                type="button"
                aria-label="Rotate 90 degrees"
                onClick={handleRotate}
                className="flex min-h-[44px] min-w-[44px] items-center justify-center gap-1.5 rounded-xl bg-white/10 px-3 text-sm font-medium hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
              >
                <RotateCw size={16} aria-hidden="true" />
              </button>
              <button
                type="button"
                onClick={() => setStep('capture')}
                className="flex min-h-[44px] items-center gap-1.5 rounded-xl bg-white/10 px-3 text-sm font-medium hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
              >
                Retake
              </button>
            </div>
            <button
              type="button"
              onClick={() => setStep('preview')}
              className="flex min-h-[44px] items-center gap-2 rounded-xl bg-violet-600 px-5 text-sm font-semibold text-white hover:bg-violet-500 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-300"
            >
              <Crop size={17} aria-hidden="true" /> Crop & Preview
            </button>
          </div>
        )}

        {step === 'preview' && (
          <div className="mx-auto flex max-w-2xl flex-col gap-3">
            {/* Filter pills */}
            <div className="flex flex-wrap items-center justify-center gap-2" role="group" aria-label="Scan filters">
              {FILTER_OPTIONS.map(({ id, label }) => {
                const active = filter === id;
                return (
                  <button
                    key={id}
                    type="button"
                    aria-pressed={active}
                    onClick={() => setFilter(id)}
                    className={`flex min-h-[44px] items-center gap-1.5 rounded-xl px-3.5 text-sm font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                      active
                        ? 'bg-violet-500/25 text-white ring-2 ring-violet-400'
                        : 'bg-white/10 text-white/80 hover:bg-white/20'
                    }`}
                  >
                    {active && <Check size={15} aria-hidden="true" />}
                    {label}
                  </button>
                );
              })}
            </div>

            {/* Action buttons */}
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={() => setStep('crop')}
                  className="flex min-h-[44px] items-center gap-1.5 rounded-xl bg-white/10 px-3 text-sm font-medium hover:bg-white/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  <Crop size={16} aria-hidden="true" /> Adjust edges
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleSave()}
                  className="flex min-h-[44px] items-center gap-1.5 rounded-xl bg-white/10 px-3 text-sm font-medium hover:bg-white/20 disabled:opacity-40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  <Download size={16} aria-hidden="true" /> Save
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleShare()}
                  className="flex min-h-[44px] items-center gap-1.5 rounded-xl bg-white/10 px-3 text-sm font-medium hover:bg-white/20 disabled:opacity-40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  <Share2 size={16} aria-hidden="true" /> Share
                </button>
              </div>
              <button
                type="button"
                disabled={busy}
                onClick={() => void handleInsert()}
                className="flex min-h-[44px] items-center gap-2 rounded-xl bg-violet-600 px-5 text-sm font-semibold text-white hover:bg-violet-500 disabled:opacity-40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-violet-300"
              >
                <ImagePlus size={17} aria-hidden="true" /> Insert into note
              </button>
            </div>
          </div>
        )}
      </footer>

      {/* Hidden file pickers */}
      <input
        ref={fileInputRef}
        hidden
        type="file"
        accept="image/*"
        onChange={(event) => {
          const file = event.currentTarget.files?.[0];
          event.currentTarget.value = '';
          if (file) void handlePickedFile(file);
        }}
      />
      <input
        ref={cameraFileInputRef}
        hidden
        type="file"
        accept="image/*"
        capture="environment"
        onChange={(event) => {
          const file = event.currentTarget.files?.[0];
          event.currentTarget.value = '';
          if (file) void handlePickedFile(file);
        }}
      />
    </div>
  );
};
