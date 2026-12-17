import Modal from "./Modal";

interface DeleteDialogProps {
  count: number;
  name: string;
  onCancel: () => void;
  onConfirm: () => void;
}

export default function DeleteDialog({ count, name, onCancel, onConfirm }: DeleteDialogProps) {
  return (
    <Modal
      title="Подтверждение удаления"
      onClose={onCancel}
      footer={(
        <>
          <button type="button" className="button button-quiet" data-autofocus onClick={onCancel}>
            Отмена
          </button>
          <button type="button" className="button button-primary" onClick={onConfirm}>
            Удалить
          </button>
        </>
      )}
    >
      <p>
        {count === 1
          ? `Переместить «${name}» в корзину?`
          : `Переместить в корзину выбранные объекты (${count})?`}
      </p>
    </Modal>
  );
}
