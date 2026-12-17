import type { FileCategory } from "../api";

export interface SearchFiltersProps {
  category: FileCategory | null;
  onCategoryChange: (category: FileCategory | null) => void;
}

export default function SearchFilters({
  category,
  onCategoryChange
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
    </div>
  );
}
