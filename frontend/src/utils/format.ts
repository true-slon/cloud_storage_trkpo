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
  return `${value.toLocaleString("ru-RU", { maximumFractionDigits: 2 })} ${units[unit]} (${exact})`;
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
    minute: "2-digit",
    second: "2-digit"
  });
}

export function formatType(properties: {
  type: "FILE" | "FOLDER";
  category: "IMAGE" | "VIDEO" | "DOCUMENT" | "AUDIO" | null;
  extension: string | null;
}): string {
  if (properties.type === "FOLDER") return "Папка";
  const categoryLabels = {
    IMAGE: "Изображение",
    VIDEO: "Видео",
    DOCUMENT: "Документ",
    AUDIO: "Аудио"
  };
  const base = properties.category ? categoryLabels[properties.category] : "Файл";
  return properties.extension
    ? `${base} (${properties.extension.toUpperCase()})`
    : base;
}

function bytesWord(value: number): string {
  const m10 = value % 10;
  const m100 = value % 100;
  if (m10 === 1 && m100 !== 11) return "байт";
  if (m10 >= 2 && m10 <= 4 && !(m100 >= 12 && m100 <= 14)) return "байта";
  return "байт";
}
