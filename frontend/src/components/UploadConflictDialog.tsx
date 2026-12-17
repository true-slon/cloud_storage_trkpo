import Modal from "./Modal";

export type UploadConflictChoice = "REPLACE" | "SKIP" | "COPY";

interface UploadConflictDialogProps {
  fileName: string;
  conflictingType: "FILE" | "FOLDER" | "SELECTION";
  canReplace: boolean;
  onChoose: (choice: UploadConflictChoice | null) => void;
}

export default function UploadConflictDialog({
  fileName,
  conflictingType,
  canReplace,
  onChoose
}: UploadConflictDialogProps) {
  const conflictDescription = {
    FILE: "В папке уже есть файл",
    FOLDER: "В папке уже есть папка",
    SELECTION: "В выбранных файлах уже есть"
  }[conflictingType];

  return (
    <Modal title="Конфликт имён при загрузке" onClose={() => onChoose(null)}>
      <p className="move-conflict-copy">{conflictDescription} «{fileName}».</p>
      {canReplace && (
        <p className="move-conflict-warning">При замене содержимое существующего файла обновится.</p>
      )}
      <div className="modal-footer move-conflict-actions">
        <button type="button" className="button button-secondary" disabled={!canReplace} onClick={() => onChoose("REPLACE")}>
          Заменить
        </button>
        <button type="button" className="button button-quiet" data-autofocus onClick={() => onChoose("SKIP")}>
          Пропустить
        </button>
        <button type="button" className="button button-primary" onClick={() => onChoose("COPY")}>
          Сохранить копию
        </button>
        <button type="button" className="button button-quiet" onClick={() => onChoose(null)}>
          Отменить загрузку
        </button>
      </div>
    </Modal>
  );
}
