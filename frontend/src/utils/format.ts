export function formatSize(sizeBytes: number): string {
  if (!Number.isFinite(sizeBytes) || sizeBytes < 0) return "—";
  const exact = `${sizeBytes.toLocaleString("ru-RU")} ${bytesWord(sizeBytes)}`;
  if (sizeBytes < 1024) return exact;
  const units = ["КБ", "МБ", "ГБ", "ТБ"];
  let value = sizeBytes / 1024;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }
  return `${value.toLocaleString("ru-RU", { maximumFractionDigits: 1 })} ${units[unit]} (${exact})`;
}

export function formatDateTime(value: string): string {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "—";
  return date.toLocaleString("ru-RU", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit"
  }).replace(", ", " ");
}

const categoryLabels = {
  IMAGE: "Изображение",
  VIDEO: "Видео",
  DOCUMENT: "Документ",
  AUDIO: "Аудио"
};

function typeLabel(label: string, extension?: string | null): string {
  return extension ? `${label} (${extension.toUpperCase()})` : label;
}

export function formatFileType(mimeType: string | null, extension?: string): string {
  const mime = mimeType?.split(";", 1)[0].trim().toLowerCase() ?? "";
  let label = "Файл";
  if (mime.startsWith("image/")) label = categoryLabels.IMAGE;
  else if (mime.startsWith("video/")) label = categoryLabels.VIDEO;
  else if (mime.startsWith("audio/")) label = categoryLabels.AUDIO;
  else if (/^application\/(zip|x-zip-compressed|x-7z-compressed|x-rar-compressed|vnd\.rar|x-tar|gzip|x-gzip)$/.test(mime)) {
    label = "Архив";
  } else if (mime.startsWith("text/") || mime === "application/pdf" || mime === "application/rtf"
      || mime === "application/msword" || mime.startsWith("application/vnd.ms-")
      || mime.startsWith("application/vnd.openxmlformats-officedocument.")
      || mime.startsWith("application/vnd.oasis.opendocument.")) {
    label = categoryLabels.DOCUMENT;
  }
  return typeLabel(label, extension);
}

export function formatType(properties: {
  type: "FILE" | "FOLDER";
  category: "IMAGE" | "VIDEO" | "DOCUMENT" | "AUDIO" | null;
  extension: string | null;
}): string {
  if (properties.type === "FOLDER") return "Папка";
  const base = properties.category ? categoryLabels[properties.category] : "Файл";
  return typeLabel(base, properties.extension);
}

function bytesWord(value: number): string {
  const m10 = value % 10;
  const m100 = value % 100;
  if (m10 === 1 && m100 !== 11) return "байт";
  if (m10 >= 2 && m10 <= 4 && !(m100 >= 12 && m100 <= 14)) return "байта";
  return "байт";
}
