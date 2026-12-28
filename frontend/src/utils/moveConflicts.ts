import type { ApiError, FileItem, FolderItem, MoveItemStatus } from "../api";
import { toObjectRef } from "./objectModel.ts";

export interface MoveConflictFlow {
  targetFolderId: string | null;
  conflicts: (FileItem | FolderItem)[];
  moved: number;
  unchanged: number;
  skipped: number;
  replaceUnavailable: boolean;
  message: string;
  missingSource?: { name: string; message: string };
}

export function advanceMoveConflict(
  flow: MoveConflictFlow,
  result: Exclude<MoveItemStatus, "CONFLICT"> | ApiError
): MoveConflictFlow {
  const [current, ...remaining] = flow.conflicts;
  const error = typeof result === "string" ? null : result;
  // Only a missing source is local to one item. All items share the destination.
  const conflicts = error && error.code !== "OBJECT_NOT_FOUND" ? [] : remaining;
  return {
    ...flow,
    conflicts,
    moved: flow.moved + (result === "MOVED" ? 1 : 0),
    unchanged: flow.unchanged + (result === "UNCHANGED" ? 1 : 0),
    skipped: flow.skipped + (result === "SKIPPED" ? 1 : 0),
    replaceUnavailable: false,
    message: "",
    missingSource: error && conflicts.length
      ? { name: toObjectRef(current).name, message: error.message }
      : undefined
  };
}
