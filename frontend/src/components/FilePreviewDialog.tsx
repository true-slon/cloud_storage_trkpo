import { useEffect, useState } from "react";
import type { FileItem } from "../api";
import { ApiError, getFilePreview } from "../api";

interface FilePreviewDialogProps {
  file: FileItem;
  onClose: () => void;
}

export default function FilePreviewDialog({ file, onClose }: FilePreviewDialogProps) {
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [text, setText] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [zoom, setZoom] = useState(100);
  const extension = file.fileExtension ? `.${file.fileExtension}` : "";
  const isImage = file.mimeType.startsWith("image/");
  const isPdf = file.mimeType === "application/pdf";
  const isText = file.mimeType === "text/plain";
  const isVideo = file.mimeType.startsWith("video/");
  const isAudio = file.mimeType.startsWith("audio/");

  useEffect(() => {
    let active = true;
    let createdUrl: string | null = null;

    setLoading(true);
    setError("");
    setObjectUrl(null);
    setText(null);
    setZoom(100);

    getFilePreview(file.id)
      .then(async ({ blob }) => {
        if (isText) {
          const content = await blob.text();
          if (active) setText(content);
          return;
        }

        createdUrl = URL.createObjectURL(blob);
        if (active) setObjectUrl(createdUrl);
      })
      .catch((reason: unknown) => {
        if (!active) return;
        if (reason instanceof ApiError && reason.code === "PREVIEW_NOT_READY") {
          setError("Предпросмотр ещё создаётся. Попробуйте открыть файл немного позже.");
        } else if (reason instanceof ApiError && reason.code === "UNSUPPORTED_TYPE") {
          setError("Просмотр этого типа файла не поддерживается.");
        } else if (reason instanceof Error) {
          setError(reason.message);
        } else {
          setError("Не удалось загрузить содержимое файла.");
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [file.id, isText]);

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
            {file.fileName}{extension}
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

        {isImage && !loading && !error && objectUrl && (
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
          {loading && <p className="preview-loading">Загружаем предпросмотр…</p>}
          {!loading && error && <p className="preview-error" role="alert">{error}</p>}
          {!loading && !error && isImage && objectUrl && (
            <img
              className="preview-image"
              src={objectUrl}
              alt={file.fileName}
              style={{ transform: `scale(${zoom / 100})` }}
            />
          )}
          {!loading && !error && isPdf && objectUrl && (
            <iframe className="preview-pdf" src={objectUrl} title={`Просмотр PDF: ${file.fileName}`} />
          )}
          {!loading && !error && isText && text !== null && (
            <pre className="preview-text">{text}</pre>
          )}
          {!loading && !error && isVideo && objectUrl && (
            <video
              className="preview-video"
              src={objectUrl}
              controls
              preload="metadata"
              aria-label={`Видеоплеер: ${file.fileName}`}
            />
          )}
          {!loading && !error && isAudio && objectUrl && (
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
