import { useCallback, useEffect, useState } from "react";
import { getTrash, restoreFromTrash, type TrashItem } from "../api";
import { problemMessage } from "../problem";
import { formatDateTime, formatSize } from "../utils/format";

export default function TrashPage({ onRestored }: { onRestored: () => void }) {
  const [items, setItems] = useState<TrashItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [restoringId, setRestoringId] = useState<string | null>(null);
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
    setRestoringId(item.trashEntryId);
    setError("");
    setSuccess("");
    try {
      const result = await restoreFromTrash(item.trashEntryId);
      setSuccess(result.notification || "Объект восстановлен");
      onRestored();
    } catch (reason) {
      setError(problemMessage(reason));
    }
    await load();
    setRestoringId(null);
  }

  return (
    <>
      <div className="page-heading">
        <div>
          <h1>Корзина</h1>
          <p className="muted">Удалённые файлы и папки.</p>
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
                      disabled={restoringId !== null}
                      onClick={() => void restore(item)}
                    >
                      Восстановить
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}
