import type { FileItem, FolderItem, ObjectType } from "../api";

export interface ObjectRef {
  type: ObjectType;
  id: string;
  name: string;
  extension: string | null;
}

export function toObjectRef(item: FileItem | FolderItem): ObjectRef {
  if ("folderName" in item) {
    return {
      type: "FOLDER",
      id: item.id,
      name: item.folderName,
      extension: null
    };
  }
  const base = item.fileName;
  const extension = item.fileExtension || null;
  const hasExtension =
    extension !== null &&
    base.toLowerCase().endsWith(`.${extension.toLowerCase()}`);
  return {
    type: "FILE",
    id: item.id,
    name: extension && !hasExtension ? `${base}.${extension}` : base,
    extension
  };
}
