interface SearchBarProps {
  value: string;
  onChange: (value: string) => void;
}

export default function SearchBar({ value, onChange }: SearchBarProps) {
  return (
    <div className="search-box" role="search">
      <span className="search-icon" aria-hidden="true">⌕</span>
      <input
        type="search"
        value={value}
        placeholder="Поиск файлов..."
        aria-label="Поиск по названию"
        autoComplete="off"
        spellCheck={false}
        onChange={(event) => onChange(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === "Escape") onChange("");
        }}
      />
      {value && (
        <button type="button" className="icon-button" aria-label="Очистить поиск" onClick={() => onChange("")}>
          ×
        </button>
      )}
    </div>
  );
}