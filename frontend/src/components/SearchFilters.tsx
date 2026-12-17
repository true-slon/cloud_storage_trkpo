import type { FileCategory } from "../api";

export type SearchScope = "all" | "folder";

export interface SearchFiltersProps {
  category: FileCategory | null;
  scope: SearchScope;
  onCategoryChange: (category: FileCategory | null) => void;
  onScopeChange: (scope: SearchScope) => void;
}

export default function SearchFilters({
  category,
  scope,
  onCategoryChange,
  onScopeChange
}: SearchFiltersProps) {
  return (
    <div className="search-filters">
      <label className="search-filter">
        <span>Тип файла</span>
        <select
          value={category ?? ""}
          onChange={(event) => onCategoryChange((event.target.value || null) as FileCategory | null)}
        >
          <option value="">Все типы</option>
          <option value="IMAGE">Изображения</option>
          <option value="VIDEO">Видео</option>
          <option value="DOCUMENT">Документы</option>
          <option value="AUDIO">Аудио</option>
        </select>
      </label>
      <label className="search-filter">
        <span>Область поиска</span>
        <select value={scope} onChange={(event) => onScopeChange(event.target.value as SearchScope)}>
          <option value="all">Всё хранилище</option>
          <option value="folder">Текущая папка</option>
        </select>
      </label>
    </div>
  );
}
