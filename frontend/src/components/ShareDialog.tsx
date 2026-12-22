import { useState } from "react";
import { createShare, revokeShare } from "../api";
import type { ObjectRef } from "../utils/objectModel";
import { problemMessage } from "../problem";
import Modal from "./Modal";

interface Props {
  object: ObjectRef;
  onClose: () => void;
  onMissing: (reason: unknown) => void;
}

export default function ShareDialog({ object, onClose, onMissing }: Props) {
  const [expires, setExpires] = useState("");
  const [link, setLink] = useState<{ id: string; url: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function changeLink() {
    setBusy(true);
    setError("");
    try {
      if (link) {
        await revokeShare(link.id);
        setLink(undefined);
      } else {
        const result = await createShare(object.type, object.id, expires ? new Date(expires).toISOString() : null);
        setLink({ id: result.id, url: new URL(result.path, window.location.origin).href });
      }
    } catch (reason) {
      setError(problemMessage(reason));
      if (!link) onMissing(reason);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal title="Публичная ссылка" onClose={() => { if (!busy) onClose(); }}>
      <p>Любой, у кого есть ссылка, сможет скачать {object.type === "FOLDER" ? "папку со всем содержимым" : "файл"} «{object.name}».</p>
      {link ? (
        <input aria-label="Ссылка для скачивания" className="field-input" readOnly
          value={link.url} onFocus={event => event.target.select()} autoFocus />
      ) : (
        <label>Действует до (пусто — без срока)
          <input type="datetime-local" className="field-input" value={expires}
            onChange={event => setExpires(event.target.value)} />
        </label>
      )}
      {error && <p className="field-error" role="alert">{error}</p>}
      <div className="modal-footer">
        <button type="button" className="button button-quiet" onClick={onClose} disabled={busy}>Закрыть</button>
        <button type="button" className="button button-primary" disabled={busy} onClick={() => void changeLink()}>
          {link ? "Отозвать ссылку" : "Создать ссылку"}
        </button>
      </div>
    </Modal>
  );
}
