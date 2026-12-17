import { useEffect, useState } from "react";
import { getFolderListing, type FolderItem } from "../api";
import { problemMessage } from "../problem";
import Modal from "./Modal";

interface FolderPickerDialogProps {
  onClose: () => void;
  onSelect: (folderId: string | null) => void;
  operation?: "move" | "copy";
}

export default function FolderPickerDialog({
  onClose,
  onSelect,
  operation = "move"
}: FolderPickerDialogProps) {
  const [breadcrumbs, setBreadcrumbs] = useState<FolderItem[]>([]);
  const [folders, setFolders] = useState<FolderItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const currentFolder = breadcrumbs.at(-1) ?? null;
  const actionLabel = operation === "copy" ? "Копировать" : "Переместить";

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError("");
    getFolderListing(currentFolder?.id ?? null)
      .then((listing) => {
        if (active) setFolders(listing.folders);
      })
      .catch((reason: unknown) => {
        if (active) setError(problemMessage(reason));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [currentFolder?.id]);

  return (
    <Modal
      title="Выберите папку назначения"
      onClose={onClose}
      footer={(
        <>
          <button type="button" className="button button-quiet" onClick={onClose}>Отмена</button>
          <button
            type="button"
            className="button button-primary"
            data-autofocus
            disabled={loading || Boolean(error)}
            onClick={() => onSelect(currentFolder?.id ?? null)}
          >
            {currentFolder
              ? `${actionLabel} в «${currentFolder.folderName}»`
              : `${actionLabel} в корень`}
          </button>
        </>
      )}
    >
      <nav className="folder-picker-breadcrumb" aria-label="Путь папки назначения">
        <button type="button" onClick={() => setBreadcrumbs([])}>Мои файлы</button>
        {breadcrumbs.map((folder, index) => (
          <span key={folder.id}>
            <span className="crumb-chevron"> / </span>
            {index === breadcrumbs.length - 1
              ? <span className="crumb-current">{folder.folderName}</span>
              : (
                <button
                  type="button"
                  onClick={() => setBreadcrumbs((current) => current.slice(0, index + 1))}
                >
                  {folder.folderName}
                </button>
              )}
          </span>
        ))}
      </nav>
      {loading ? (
        <p className="properties-status">Загружаем папки…</p>
      ) : error ? (
        <p className="field-error" role="alert">{error}</p>
      ) : folders.length ? (
        <div className="folder-picker-list">
          {folders.map((folder) => (
            <button
              type="button"
              className="folder-picker-item"
              key={folder.id}
              onClick={() => setBreadcrumbs((current) => [...current, folder])}
            >
              <span className="folder-picker-icon">▰</span>
              <span>{folder.folderName}</span>
              <span aria-hidden="true">›</span>
            </button>
          ))}
        </div>
      ) : (
        <p className="properties-status">В этой папке нет вложенных папок.</p>
      )}
    </Modal>
  );
}
