import Modal from "./Modal";

export type UploadConflictChoice = "REPLACE" | "SKIP" | "COPY";

interface UploadConflictDialogProps {
  fileName: string;
  conflictingType: "FILE" | "FOLDER" | "SELECTION";
  onChoose: (choice: UploadConflictChoice | null) => void;
}

export default function UploadConflictDialog({
  fileName,
  conflictingType,
  onChoose
}: UploadConflictDialogProps) {
  const conflictDescription = {
    FILE: "В текущей папке уже есть файл",
    FOLDER: "В текущей папке уже есть папка",
    SELECTION: "Среди выбранных файлов уже есть файл"
  }[conflictingType];

  return (
    <Modal title="Конфликт имён при загрузке" onClose={() => onChoose(null)}>
      <p className="upload-conflict-copy">{conflictDescription} «<bdi>{fileName}</bdi>».</p>
      <div className="modal-footer upload-conflict-actions">
        {conflictingType === "FILE" && (
          <button type="button" className="button button-secondary" onClick={() => onChoose("REPLACE")}>
            Заменить
          </button>
        )}
        <button type="button" className="button button-quiet" data-autofocus onClick={() => onChoose("SKIP")}>
          Пропустить
        </button>
        <button type="button" className="button button-primary" onClick={() => onChoose("COPY")}>
          Сохранить копию
        </button>
      </div>
    </Modal>
  );
}
