import {
  useCallback,
  useMemo,
  useState,
  type MouseEvent as ReactMouseEvent,
  type SyntheticEvent
} from "react";
import type { FileItem, FolderItem } from "../api";
import ShareDialog from "../components/ShareDialog";
import ContextMenu from "../components/ContextMenu";
import RenameDialog from "../components/RenameDialog";
import PropertiesDialog from "../components/PropertiesDialog";
import { toObjectRef } from "../utils/objectModel";

interface UseObjectActionsOptions {
  onChanged?: () => void;
  onMissing: (reason: unknown) => void;
  onMove?: () => void;
  onCopy?: () => void;
  onDelete?: () => void;
  onDownload?: () => void;
  onPreview?: () => void;
}

export default function useObjectActions(
  item: FileItem | FolderItem,
  options: UseObjectActionsOptions
) {
  const object = useMemo(() => toObjectRef(item), [item]);
  const [menu, setMenu] = useState<{ x: number; y: number } | null>(null);
  const [dialog, setDialog] = useState<"rename" | "properties" | "share" | null>(null);

  const onContextMenu = useCallback((event: ReactMouseEvent) => {
    event.preventDefault();
    event.stopPropagation();
    setMenu({ x: event.clientX, y: event.clientY });
  }, []);

  const closeMenu = useCallback(() => setMenu(null), []);
  const closeRename = useCallback(() => setDialog(null), []);
  const closeProperties = useCallback(() => {
    setDialog(null);
    options.onChanged?.();
  }, [options]);

  const stop = useCallback((event: SyntheticEvent) => {
    event.stopPropagation();
  }, []);

  const items = [
    ...(options.onPreview
      ? [{ key: "preview", label: "Открыть", icon: "👁", onSelect: () => options.onPreview?.() }]
      : []),
    { key: "share", label: "Публичная ссылка", icon: "↗", onSelect: () => setDialog("share") },
    { key: "download", label: "Скачать", icon: "⬇", onSelect: () => options.onDownload?.() },
    { key: "move", label: "Переместить", icon: "↗", onSelect: () => options.onMove?.() },
    { key: "copy", label: "Копировать", icon: "⧉", onSelect: () => options.onCopy?.() },
    { key: "rename", label: "Переименовать", icon: "✏️", onSelect: () => setDialog("rename") },
    { key: "properties", label: "Свойства", icon: "ℹ️", onSelect: () => setDialog("properties") },
    { key: "delete", label: "Удалить", icon: "🗑", onSelect: () => options.onDelete?.() }
  ];

  const overlays = (
    <span
      className="object-overlays"
      onClick={stop}
      onDoubleClick={stop}
      onContextMenu={stop}
    >
      {menu && <ContextMenu x={menu.x} y={menu.y} items={items} onClose={closeMenu} />}
      {dialog === "rename" && (
        <RenameDialog
          object={object}
          onClose={closeRename}
          onMissing={options.onMissing}
          onRenamed={() => options.onChanged?.()}
        />
      )}
      {dialog === "properties" && (
        <PropertiesDialog object={object} onClose={closeProperties} onMissing={options.onMissing} />
      )}
      {dialog === "share" && (
        <ShareDialog object={object} onClose={() => setDialog(null)} onMissing={options.onMissing} />
      )}
    </span>
  );

  return { onContextMenu, overlays };
}
