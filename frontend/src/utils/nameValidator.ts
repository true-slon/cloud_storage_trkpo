import type { ObjectRef } from "./objectModel";

export const MAX_NAME_LENGTH = 255;

export type NameErrorCode =
  | "NAME_EMPTY"
  | "NAME_TOO_LONG"
  | "NAME_INVALID_CHARACTER";

export const NAME_ERROR_MESSAGES: Record<NameErrorCode, string> = {
  NAME_EMPTY: "Название не может быть пустым",
  NAME_TOO_LONG: "Название не должно превышать 255 символов",
  NAME_INVALID_CHARACTER: "Недопустимый символ в названии"
};

const EDGE_WHITESPACE = /[\t-\r\u001C-\u001F \u1680\u2000-\u2006\u2008-\u200A\u2028\u2029\u205F\u3000]/;
const ALLOWED_CHARACTER = /^[\p{L}\p{Nd} _-]$/u;

export function stripName(name: string | null | undefined): string {
  if (name == null) return "";
  let start = 0;
  let end = name.length;
  while (start < end && EDGE_WHITESPACE.test(name[start])) start++;
  while (end > start && EDGE_WHITESPACE.test(name[end - 1])) end--;
  return name.slice(start, end);
}

export function validateName(
  raw: string,
  { isFile = false }: { isFile?: boolean } = {}
): NameErrorCode | null {
  const name = stripName(raw);
  if (name === "") return "NAME_EMPTY";

  const characters = Array.from(name);
  if (characters.length > MAX_NAME_LENGTH) return "NAME_TOO_LONG";

  let dots = 0;
  for (const character of characters) {
    if (ALLOWED_CHARACTER.test(character)) continue;
    if (character === "." && isFile) {
      dots += 1;
      continue;
    }
    return "NAME_INVALID_CHARACTER";
  }

  if (dots > 1) return "NAME_INVALID_CHARACTER";
  if (dots === 1 && (name.startsWith(".") || name.endsWith("."))) {
    return "NAME_INVALID_CHARACTER";
  }
  return null;
}

export function nameErrorMessage(code: NameErrorCode | null): string | null {
  return code ? NAME_ERROR_MESSAGES[code] : null;
}

export function withInheritedExtension(
  newName: string,
  oldExtension: string | null
): string {
  const name = stripName(newName);
  const extension = stripName(oldExtension);
  if (name === "" || name.includes(".") || extension === "") return name;
  return `${name}.${extension}`;
}

export function validateRename(value: string, object: ObjectRef) {
  const name = stripName(value);
  const isFile = object.type === "FILE";
  const finalName = isFile ? withInheritedExtension(name, object.extension) : name;
  const unchanged = finalName === object.name;
  const validationCode = unchanged ? null : validateName(finalName, { isFile });
  return { name, finalName, unchanged, validationCode };
}
