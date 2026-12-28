import { useEffect, useRef, useState, type FormEvent } from "react";
import type { MoveConflictResolution } from "../api";
import type { ObjectRef } from "../utils/objectModel";
import { nameErrorMessage, validateRename } from "../utils/nameValidator";
import Modal from "./Modal";

interface MoveConflictDialogProps {
  object: ObjectRef;
  busy: boolean;
  message: string;
  missingSource?: { name: string; message: string };
  replaceUnavailable: boolean;
  onClearMessage: () => void;
  onResolve: (resolution: MoveConflictResolution, newName?: string) => Promise<void>;
  onCancel: () => void;
}

export default function MoveConflictDialog({
  object,
  busy,
  message,
  missingSource,
  replaceUnavailable,
  onClearMessage,
  onResolve,
  onCancel
}: MoveConflictDialogProps) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [renaming, setRenaming] = useState(false);
  const [value, setValue] = useState(object.name);
  const isFile = object.type === "FILE";
  const { finalName, unchanged, validationCode } = validateRename(value, object);
  const validationMessage = unchanged
    ? "Введите другое название"
    : nameErrorMessage(validationCode);

  useEffect(() => {
    if (!renaming) return;
    const input = inputRef.current;
    if (!input) return;
    input.focus();
    const dot = object.name.lastIndexOf(".");
    if (isFile && dot > 0) {
      input.setSelectionRange(0, dot);
    } else {
      input.select();
    }
  }, [isFile, object.name, renaming]);

  function submitRename(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || validationCode || unchanged) {
      inputRef.current?.focus();
      return;
    }
    onClearMessage();
    void onResolve("RENAME", finalName);
  }

  return (
    <Modal
      title="Конфликт имён при перемещении"
      onClose={() => {
        if (!busy) onCancel();
      }}
    >
      {missingSource && (
        <p className="field-error" role="alert">
          «<bdi>{missingSource.name}</bdi>»<br />
          {missingSource.message}
        </p>
      )}
      <p className="move-conflict-copy">
        В папке назначения уже есть {isFile ? "файл" : "папка"} «{object.name}».
      </p>
      <p className="move-conflict-warning" role="note">При замене прежний объект попадёт в корзину.</p>
      {message && (
        <p className="field-error" id="move-conflict-server-error" role="alert">{message}</p>
      )}
      {renaming ? (
        <form onSubmit={submitRename} noValidate>
          <label className="field-label" htmlFor="move-conflict-name">Новое название</label>
          <input
            id="move-conflict-name"
            ref={inputRef}
            data-autofocus
            className={`field-input${validationMessage || message ? " invalid" : ""}`}
            value={value}
            autoComplete="off"
            spellCheck={false}
            aria-invalid={validationMessage || message ? "true" : "false"}
            aria-describedby={[
              validationMessage ? "move-conflict-error" : "",
              message ? "move-conflict-server-error" : ""
            ].filter(Boolean).join(" ") || undefined}
            onChange={(event) => {
              setValue(event.target.value);
              onClearMessage();
            }}
          />
          {validationMessage && (
            <p className="field-error" id="move-conflict-error" role="alert">{validationMessage}</p>
          )}
          <div className="modal-footer move-conflict-actions">
            <button
              type="button"
              className="button button-quiet"
              disabled={busy}
              onClick={() => {
                setRenaming(false);
                onClearMessage();
              }}
            >
              Назад
            </button>
            <button
              type="submit"
              className="button button-primary"
              disabled={busy || Boolean(validationMessage)}
            >
              {busy ? "Перемещаем…" : "Переименовать и переместить"}
            </button>
          </div>
        </form>
      ) : (
        <div className="modal-footer move-conflict-actions">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy || replaceUnavailable}
            onClick={() => {
              onClearMessage();
              void onResolve("REPLACE");
            }}
          >
            Заменить
          </button>
          <button
            type="button"
            className="button button-quiet"
            disabled={busy}
            onClick={() => {
              onClearMessage();
              void onResolve("SKIP");
            }}
          >
            Пропустить
          </button>
          <button
            type="button"
            className="button button-primary"
            disabled={busy}
            onClick={() => {
              onClearMessage();
              setRenaming(true);
            }}
          >
            Переименовать
          </button>
        </div>
      )}
    </Modal>
  );
}
