import { ApiError } from "./api";

const MESSAGES: Record<string, string> = {
  NAME_EMPTY: "Название не может быть пустым",
  NAME_TOO_LONG: "Название не должно превышать 255 символов",
  NAME_INVALID_CHARACTER: "Недопустимый символ в названии",
  NAME_CONFLICT: "Объект с таким названием уже существует",
  OBJECT_NOT_FOUND: "Объект не найден. Возможно, он был удалён",
  ACCESS_DENIED: "Нет доступа к объекту"
};

export function problemMessage(reason: unknown): string {
  if (reason instanceof ApiError) {
    if (reason.code && MESSAGES[reason.code]) return MESSAGES[reason.code];
    return reason.message;
  }
  if (reason instanceof Error) {
    return "Не удалось связаться с сервером. Проверьте подключение и повторите попытку";
  }
  return "Не удалось выполнить операцию. Повторите попытку позже";
}
