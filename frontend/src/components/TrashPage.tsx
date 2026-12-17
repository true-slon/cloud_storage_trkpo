import { useCallback, useEffect, useState } from "react";
import { deleteFromTrash, emptyTrash, getTrash, restoreFromTrash, type TrashItem } from "../api";
import Modal from "./Modal";
import { problemMessage } from "../problem";
import { formatDateTime, formatSize } from "../utils/format";

export default function TrashPage({ onChanged }: { onChanged: () => void }) {
  const [items, setItems] = useState<TrashItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [confirm, setConfirm] = useState<{ item: TrashItem | null } | null>(null);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setItems(await getTrash());
    } catch (reason) {
      setError(problemMessage(reason));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  async function restore(item: TrashItem) {
    setBusy(true);
    setError("");
    setSuccess("");
    try {
      const result = await restoreFromTrash(item.trashEntryId);
      setSuccess(result.notification || "Объект восстановлен");
      onChanged();
    } catch (reason) {
      setError(problemMessage(reason));
    }
    await load();
    setBusy(false);
  }

  async function purge(item: TrashItem | null) {
    setConfirm(null);
    setBusy(true);
    setError("");
    setSuccess("");
    try {
      if (item) {
        await deleteFromTrash(item.trashEntryId);
        setSuccess("Объект удалён безвозвратно");
      } else {
        await emptyTrash();
        setSuccess("Корзина очищена");
      }
      onChanged();
    } catch (reason) {
      setError(problemMessage(reason));
    }
    await load();
    setBusy(false);
  }

  return (
    <>
      <div className="page-heading">
        <div>
          <h1>Корзина</h1>
          <p className="muted">Удалённые файлы и папки.</p>
        </div>
        <div className="actions">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy || loading || !items.length}
            onClick={() => setConfirm({ item: null })}
          >
            Очистить всё
          </button>
        </div>
      </div>

      {error && <div className="notice notice-error" role="alert"><span>!</span><p>{error}</p></div>}
      {success && <div className="notice notice-success" role="status"><span>✓</span><p>{success}</p></div>}

      {loading && !items.length ? (
        <div className="loading-state"><span className="spinner" />Загружаем корзину…</div>
      ) : !items.length ? (
        <div className="empty-state"><h3>Корзина пуста</h3></div>
      ) : (
        <div className="trash-table-wrap">
          <table className="trash-table">
            <thead>
              <tr>
                <th>Название</th>
                <th>Исходный путь</th>
                <th>Размер</th>
                <th>Дата удаления</th>
                <th>Дней до удаления</th>
                <th aria-label="Действия" />
              </tr>
            </thead>
            <tbody>
              {items.map((item) => (
                <tr key={item.trashEntryId}>
                  <td>{item.objectType === "FOLDER" ? "📁" : "📄"} {item.name}</td>
                  <td>{item.originalPath}</td>
                  <td>{formatSize(item.sizeBytes)}</td>
                  <td>{formatDateTime(item.deletedAt)}</td>
                  <td>{item.daysUntilAutoDelete}</td>
                  <td>
                    <button
                      type="button"
                      className="button button-secondary"
                      disabled={busy}
                      onClick={() => void restore(item)}
                    >
                      Восстановить
                    </button>
                    <button
                      type="button"
                      className="button button-quiet"
                      disabled={busy}
                      onClick={() => setConfirm({ item })}
                    >
                      Удалить
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {confirm && (
        <Modal
          title="Безвозвратное удаление"
          onClose={() => setConfirm(null)}
          footer={(
            <>
              <button type="button" className="button button-quiet" data-autofocus onClick={() => setConfirm(null)}>
                Отмена
              </button>
              <button type="button" className="button button-primary" onClick={() => void purge(confirm.item)}>
                Удалить
              </button>
            </>
          )}
        >
          <p>
            {confirm.item
              ? `Удалить «${confirm.item.name}» безвозвратно?`
              : "Удалить все объекты из корзины безвозвратно?"}
            {" "}Восстановить будет нельзя.
          </p>
        </Modal>
      )}
    </>
  );
}
