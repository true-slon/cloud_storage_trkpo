import { useEffect, useState } from "react";
import { getObjectProperties, type ObjectProperties } from "../api";
import type { ObjectRef } from "../utils/objectModel";
import { formatDateTime, formatSize, formatType } from "../utils/format";
import { problemMessage } from "../problem";
import Modal from "./Modal";

interface PropertiesDialogProps {
  object: ObjectRef;
  onClose: () => void;
  onMissing: (reason: unknown) => void;
}

export default function PropertiesDialog({ object, onClose, onMissing }: PropertiesDialogProps) {
  const [data, setData] = useState<ObjectProperties | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError("");
    getObjectProperties(object.type, object.id)
      .then((properties) => {
        if (active) setData(properties);
      })
      .catch((reason) => {
        if (!active) return;
        setError(problemMessage(reason));
        onMissing(reason);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [object.id, object.type]);

  const footer = (
    <button type="button" className="btn btn-primary" data-autofocus onClick={onClose}>
      Закрыть
    </button>
  );

  let body;
  if (loading) {
    body = <p className="properties-status">Загрузка свойств…</p>;
  } else if (error) {
    body = <p className="field-error" role="alert">{error}</p>;
  } else if (data) {
    const rows = [
      ["Название", data.name],
      ["Тип", formatType(data)],
      ["Размер", formatSize(data.sizeBytes)],
      ["Расположение", data.fullPath],
      ["Создан", formatDateTime(data.createdAt)],
      ["Изменён", formatDateTime(data.updatedAt)]
    ];
    body = (
      <>
        <dl className="properties-list">
          {rows.map(([label, value]) => (
            <div className="properties-row" key={label}>
              <dt>{label}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
        {data.type === "FOLDER" && (
          <p className="properties-hint">
            Размер папки — суммарный размер вложенных файлов, не считая находящихся в корзине.
          </p>
        )}
      </>
    );
  }

  return (
    <Modal title="Свойства" onClose={onClose} footer={footer}>
      {body}
    </Modal>
  );
}
