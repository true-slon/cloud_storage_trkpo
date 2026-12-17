import SearchBar from "./SearchBar";
import SearchFilters, { type SearchFiltersProps } from "./SearchFilters";

interface SearchPanelProps extends SearchFiltersProps {
  query: string;
  onQueryChange: (query: string) => void;
}

export default function SearchPanel({ query, onQueryChange, ...filters }: SearchPanelProps) {
  return (
    <div className="search-panel" role="search" aria-label="Поиск по хранилищу">
      <SearchBar value={query} onChange={onQueryChange} />
      <SearchFilters {...filters} />
    </div>
  );
}
