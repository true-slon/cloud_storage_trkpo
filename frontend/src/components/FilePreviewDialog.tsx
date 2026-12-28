import { useEffect, useState } from "react";
import type { FileItem } from "../api";
import { ApiError, waitForFilePreview } from "../api";
import { problemMessage } from "../problem";

interface FilePreviewDialogProps {
  file: FileItem;
  onClose: () => void;
  onMissing: (reason: unknown) => void;
  onDownload: () => void;
}

type PreviewState = "loading" | "pending" | "delayed" | "failed" | "ready" | "error";

export default function FilePreviewDialog({ file, onClose, onMissing, onDownload }: FilePreviewDialogProps) {
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [text, setText] = useState<string | null>(null);
  const [state, setState] = useState<PreviewState>("loading");
  const [attempt, setAttempt] = useState(0);
  const [error, setError] = useState("");
  const [zoom, setZoom] = useState(100);
  const extension = file.fileExtension ? `.${file.fileExtension}` : "";
  const [mime, setMime] = useState(file.mimeType);
  const [name, setName] = useState(file.fileName + extension);
  const isImage = mime.startsWith("image/");
  const isPdf = mime === "application/pdf";
  const isText = mime === "text/plain";
  const isVideo = mime.startsWith("video/");
  const isAudio = mime.startsWith("audio/");

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let createdUrl: string | null = null;

    setState("loading");
    setError("");
    setObjectUrl(null);
    setText(null);
    setZoom(100);

    waitForFilePreview(file.id, signal, () => setState("pending"))
      .then(async ({ blob, name }) => {
        if (signal.aborted) return;
        const type = blob.type.split(";")[0];
        setMime(type);
        if (name) setName(name);
        if (type === "text/plain") {
          const content = await blob.text();
          if (signal.aborted) return;
          setText(content);
        } else {
          createdUrl = URL.createObjectURL(blob);
          setObjectUrl(createdUrl);
        }
        setState("ready");
      })
      .catch((reason: unknown) => {
        if (signal.aborted) return;
        if (reason instanceof ApiError && reason.status === 404) {
          onClose();
          onMissing(reason);
        } else if (reason instanceof ApiError && reason.code === "PREVIEW_NOT_READY") {
          setState("delayed");
        } else if (reason instanceof ApiError && reason.code === "PREVIEW_GENERATION_FAILED") {
          setState("failed");
        } else {
          setError(problemMessage(reason));
          setState("error");
        }
      });

    return () => {
      controller.abort();
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [file.id, attempt]);

  useEffect(() => {
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") onClose();
    }
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [onClose]);

  return (
    <div
      className="modal-backdrop"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <section
        className="modal preview-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="file-preview-title"
      >
        <header className="preview-modal-header">
          <h2 className="preview-modal-title" id="file-preview-title">
            {name}
          </h2>
          <button
            type="button"
            className="preview-close"
            aria-label="Закрыть просмотр"
            onClick={onClose}
          >
            ×
          </button>
        </header>

        {isImage && state === "ready" && objectUrl && (
          <div className="preview-toolbar" aria-label="Масштаб изображения">
            <button
              type="button"
              aria-label="Уменьшить"
              title="Уменьшить"
              disabled={zoom <= 25}
              onClick={() => setZoom((value) => Math.max(25, value - 25))}
            >
              −
            </button>
            <span className="preview-zoom-value">{zoom}%</span>
            <button
              type="button"
              aria-label="Увеличить"
              title="Увеличить"
              disabled={zoom >= 300}
              onClick={() => setZoom((value) => Math.min(300, value + 25))}
            >
              +
            </button>
            <button type="button" onClick={() => setZoom(100)}>Сбросить</button>
          </div>
        )}

        <div className="preview-content">
          {state === "loading" && <p role="status">Загружаем предпросмотр…</p>}
          {state === "pending" && <p role="status">Предпросмотр ещё не готов. Проверяем автоматически…</p>}
          {state === "delayed" && <p role="status">Предпросмотр пока не готов. Проверьте ещё раз позже.</p>}
          {state === "failed" && <p role="alert">Не удалось создать предпросмотр. Можно скачать оригинал.</p>}
          {state === "error" && <p className="preview-error" role="alert">{error}</p>}
          {(state === "pending" || state === "delayed" || state === "failed") && (
            <div className="preview-actions">
              {state === "delayed" && (
                <button type="button" className="button button-secondary" onClick={() => setAttempt(n => n + 1)}>
                  Проверить ещё раз
                </button>
              )}
              <button type="button" className="button button-primary" onClick={onDownload}>
                Скачать оригинал
              </button>
            </div>
          )}
          {state === "ready" && isImage && objectUrl && (
            <img
              className="preview-image"
              src={objectUrl}
              alt={file.fileName}
              style={{ transform: `scale(${zoom / 100})` }}
            />
          )}
          {state === "ready" && isPdf && objectUrl && (
            <iframe className="preview-pdf" src={objectUrl} title={`Просмотр PDF: ${file.fileName}`} />
          )}
          {state === "ready" && isText && text !== null && (
            <pre className="preview-text">{text}</pre>
          )}
          {state === "ready" && isVideo && objectUrl && (
            <video
              className="preview-video"
              src={objectUrl}
              controls
              preload="metadata"
              aria-label={`Видеоплеер: ${file.fileName}`}
            />
          )}
          {state === "ready" && isAudio && objectUrl && (
            <audio
              className="preview-audio"
              src={objectUrl}
              controls
              preload="metadata"
              aria-label={`Аудиоплеер: ${file.fileName}`}
            />
          )}
        </div>
      </section>
    </div>
  );
}
