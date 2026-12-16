import { useEffect, useRef, useState, type FormEvent } from "react";
import { renameObject } from "../api";
import type { ObjectRef } from "../utils/objectModel";
import { problemMessage } from "../problem";
import Modal from "./Modal";

interface RenameDialogProps {
  object: ObjectRef;
  onClose: () => void;
  onRenamed: () => void;
}

export default function RenameDialog({
  object,
  onClose,
  onRenamed
}: RenameDialogProps) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [value, setValue] = useState(object.name);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const input = inputRef.current;
    if (!input) return;
    input.focus();
    const dot = object.name.lastIndexOf(".");
    if (object.type === "FILE" && dot > 0) {
      input.setSelectionRange(0, dot);
    } else {
      input.select();
    }
  }, [object.name, object.type]);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    const name = value.trim();
    if (name === object.name) {
      onClose();
      return;
    }
    setBusy(true);
    setError("");
    try {
      await renameObject(object.type, object.id, name);
      onRenamed();
      onClose();
    } catch (reason) {
      setError(problemMessage(reason));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal
      title={object.type === "FOLDER" ? "Переименовать папку" : "Переименовать файл"}
      onClose={onClose}
    >
      <form onSubmit={submit} noValidate>
        <label className="field-label" htmlFor="rename-input">Новое название</label>
        <input
          id="rename-input"
          ref={inputRef}
          data-autofocus
          className={`field-input${error ? " invalid" : ""}`}
          value={value}
          autoComplete="off"
          spellCheck={false}
          aria-invalid={error ? "true" : "false"}
          onChange={(event) => {
            setValue(event.target.value);
            if (error) setError("");
          }}
        />
        {error && <p className="field-error" role="alert">{error}</p>}
        <div className="modal-footer">
          <button type="button" className="btn" onClick={onClose}>Отмена</button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {busy ? "Переименование…" : "Переименовать"}
          </button>
        </div>
      </form>
    </Modal>
  );
}
