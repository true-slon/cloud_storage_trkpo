import { useEffect, useId, useRef, useState } from "react";
import type { FolderItem } from "../api";

interface FolderBreadcrumbsProps {
  folders: FolderItem[];
  onNavigate: (index: number) => void;
  picker?: boolean;
}

export default function FolderBreadcrumbs({ folders, onNavigate, picker = false }: FolderBreadcrumbsProps) {
  const nav = useRef<HTMLElement>(null);
  const rootButton = useRef<HTMLButtonElement>(null);
  const [visibleCount, setVisibleCount] = useState(2);

  useEffect(() => {
    const observer = new ResizeObserver(([entry]) => {
      // Always keep the parent and the current folder within reach.
      setVisibleCount(Math.max(2, Math.floor(entry.contentRect.width / 150)));
    });
    observer.observe(nav.current!);
    return () => observer.disconnect();
  }, []);

  function navigate(index: number) {
    // The activated ancestor becomes the current, non-interactive segment.
    rootButton.current?.focus({ preventScroll: true });
    onNavigate(index);
  }

  const hiddenCount = Math.max(0, folders.length - visibleCount);
  return (
    <nav
      ref={nav}
      className={picker ? "breadcrumb folder-picker-breadcrumb" : "breadcrumb"}
      aria-label={picker ? "Путь папки назначения" : "Путь к текущей папке"}
    >
      <button
        type="button"
        ref={rootButton}
        data-autofocus={picker || undefined}
        className="crumb-root"
        aria-current={folders.length === 0 ? "page" : undefined}
        onClick={() => onNavigate(-1)}
      >
        Мои файлы
      </button>
      {hiddenCount > 0 && (
        <HiddenFolders folders={folders.slice(0, hiddenCount)} onNavigate={navigate} />
      )}
      {folders.slice(hiddenCount).map((folder, offset) => {
        const index = hiddenCount + offset;
        return (
          <span className="breadcrumb-part" key={folder.id}>
            <span className="crumb-chevron" aria-hidden="true">/</span>
            {index === folders.length - 1 ? (
              <span className="crumb-current" aria-current="page" title={folder.folderName}>
                {folder.folderName}
              </span>
            ) : (
              <button type="button" title={folder.folderName} onClick={() => navigate(index)}>
                {folder.folderName}
              </button>
            )}
          </span>
        );
      })}
    </nav>
  );
}

function HiddenFolders({ folders, onNavigate }: FolderBreadcrumbsProps) {
  const [open, setOpen] = useState(false);
  const listId = useId();
  const container = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    function closeOutside(event: PointerEvent) {
      if (!container.current?.contains(event.target as Node)) setOpen(false);
    }
    document.addEventListener("pointerdown", closeOutside);
    return () => document.removeEventListener("pointerdown", closeOutside);
  }, [open]);

  return (
    <div
      className="crumb-more"
      ref={container}
      onBlur={event => {
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setOpen(false);
      }}
      onKeyDown={event => {
        if (open && event.key === "Escape") {
          event.stopPropagation();
          setOpen(false);
          trigger.current?.focus();
        }
      }}
    >
      <span className="crumb-chevron" aria-hidden="true">/</span>
      <button
        type="button"
        ref={trigger}
        className="crumb-toggle"
        aria-label="Промежуточные папки"
        aria-expanded={open}
        aria-controls={open ? listId : undefined}
        title="Промежуточные папки"
        onClick={() => setOpen(!open)}
      >
        …
      </button>
      {open && (
        <div className="crumb-list" id={listId}>
          {folders.map((folder, index) => (
            <button
              type="button"
              key={folder.id}
              onClick={() => {
                setOpen(false);
                onNavigate(index);
              }}
            >
              {folder.folderName}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
