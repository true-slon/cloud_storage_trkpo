import type { SearchState } from "../hooks/useSearch";
import type { SearchResult } from "../api";

interface SearchResultsProps {
  query: string;
  state: SearchState;
  errorText: string;
}

export default function SearchResults({ query, state, errorText }: SearchResultsProps) {
  const needle = query.trim();
  const { status, results } = state;

  if (status === "error") {
    return <div className="search-state notice-error" role="alert">{errorText}</div>;
  }
  if (status !== "ready" && !results.length) {
    return <div className="loading-state"><span className="spinner" />Ищем…</div>;
  }
  if (status === "ready" && !results.length) {
    return (
      <div className="empty-state">
        <div className="empty-illustration">⌕</div>
        <h3>Ничего не найдено</h3>
        <p>Нет файлов и папок, в названии которых есть «{needle}».</p>
      </div>
    );
  }

  return (
    <>
      <div className="list-heading">
        <div><h2>Результаты поиска</h2><span aria-live="polite">Найдено: {results.length}</span></div>
      </div>
      <div className={`file-table${status === "loading" ? " is-stale" : ""}`} aria-busy={status === "loading"}>
        <div className="table-head"><span>Название</span><span>Тип</span><span>Размер</span><span>Изменён</span></div>
        {results.map((result) => (
          <div className="file-row search-row" key={`${result.type}:${result.id}`}>
            <span className="file-name-cell">
              <span className={`file-icon ${iconClass(result)}`}>{result.type === "FOLDER" ? "▰" : "▤"}</span>
              <span className="search-name">
                <span className="file-name">{highlight(result.name, needle)}</span>
                <span className="search-path" title={result.fullPath}>{result.fullPath}</span>
              </span>
            </span>
            <span className="file-type">{result.type === "FOLDER" ? "Папка" : result.mimeType ?? "Файл"}</span>
            <span className="file-size">{result.fileSizeBytes === null ? "—" : formatSize(result.fileSizeBytes)}</span>
            <span className="file-date">{formatDate(result.updatedAt)}</span>
          </div>
        ))}
      </div>
    </>
  );
}

function iconClass(result: SearchResult): string {
  if (result.type === "FOLDER") return "folder-icon";
  return result.mimeType?.startsWith("image/") ? "image-icon" : "document-icon";
}

function highlight(name: string, needle: string) {
  if (!needle) return name;
  const escaped = needle.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const match = new RegExp(escaped, "iu").exec(name);
  if (!match) return name;
  const end = match.index + match[0].length;
  return (
    <>
      {name.slice(0, match.index)}
      <mark>{name.slice(match.index, end)}</mark>
      {name.slice(end)}
    </>
  );
}

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} Б`;
  const units = ["КБ", "МБ", "ГБ", "ТБ"];
  let value = bytes;
  let unit = -1;
  do {
    value /= 1024;
    unit += 1;
  } while (value >= 1024 && unit < units.length - 1);
  return `${value.toLocaleString("ru-RU", { maximumFractionDigits: 1 })} ${units[unit]}`;
}

function formatDate(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "—";
  return new Intl.DateTimeFormat("ru-RU", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit"
  }).format(date).replace(", ", " ");
}