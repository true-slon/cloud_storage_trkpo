import { formatDateTime, formatFileType, formatSize } from "../utils/format";
import type { SearchState } from "../hooks/useSearch";
import type { SearchResult } from "../api";

interface SearchResultsProps {
  query: string;
  state: SearchState;
  errorText: string;
  openingResult: SearchResult | null;
  onOpenFolder: (result: SearchResult) => void;
}

export default function SearchResults({
  query,
  state,
  errorText,
  openingResult,
  onOpenFolder
}: SearchResultsProps) {
  const needle = query.trim();
  const { status, results } = state;

  if (status === "error") {
    return <div className="search-state notice-error" role="alert">{errorText}</div>;
  }
  if (status !== "ready") {
    return <div className="loading-state" role="status"><span className="spinner" />Ищем…</div>;
  }
  if (!results.length) {
    return (
      <div className="empty-state">
        <div className="empty-illustration">⌕</div>
        <h3>Ничего не найдено</h3>
        <p>По запросу «{needle}» с выбранными фильтрами ничего не найдено.</p>
      </div>
    );
  }

  return (
    <div className="file-table search-results">
      <div className="table-head"><span>Название</span><span>Тип</span><span>Размер</span><span>Изменён</span></div>
      {results.map((result) => (
        <div className="file-row search-row" key={`${result.type}:${result.id}`}>
          <span className="file-name-cell">
            <span className={`file-icon ${iconClass(result)}`}>{result.type === "FOLDER" ? "▰" : "▤"}</span>
            <span className="search-name">
              <span className="file-name">{highlight(result.name, needle)}</span>
              <span className="search-path" title={result.fullPath}>{result.fullPath}</span>
              <button
                type="button"
                className="search-open-folder"
                aria-label={`Открыть папку для «${result.name}»`}
                disabled={openingResult !== null}
                onClick={() => onOpenFolder(result)}
              >
                {openingResult === result ? "Открываем…" : "Открыть папку"}
              </button>
            </span>
          </span>
          <span className="file-type">{result.type === "FOLDER" ? "Папка" : formatFileType(result.mimeType)}</span>
          <span className="file-size">{result.fileSizeBytes === null ? "—" : formatSize(result.fileSizeBytes)}</span>
          <span className="file-date">{formatDateTime(result.updatedAt)}</span>
        </div>
      ))}
    </div>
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
