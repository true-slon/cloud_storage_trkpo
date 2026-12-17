export const MIN_PASSWORD_LENGTH = 8;

export const AUTH_MESSAGES = {
  EMAIL_INVALID: "Некорректный email",
  PASSWORD_TOO_SHORT: "Пароль должен содержать не менее 8 символов",
  USER_ALREADY_EXISTS: "Пользователь с таким email уже существует",
  INVALID_CREDENTIALS: "Неверный email или пароль"
} as const;

const EMAIL_PATTERN = /^[^\p{Z}\p{Cc}\uFEFF@]+@[^\p{Z}\p{Cc}\uFEFF@.]+(?:\.[^\p{Z}\p{Cc}\uFEFF@.]+)+$/u;

export function validateEmail(email: string): string | null {
  return EMAIL_PATTERN.test(email.trim())
    ? null
    : AUTH_MESSAGES.EMAIL_INVALID;
}

export function validatePassword(password: string): string | null {
  return Array.from(password).length >= MIN_PASSWORD_LENGTH
    ? null
    : AUTH_MESSAGES.PASSWORD_TOO_SHORT;
}
