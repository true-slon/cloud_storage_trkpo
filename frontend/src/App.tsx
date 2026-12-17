import { useCallback, useEffect, useMemo, useState } from "react";
import type { ChangeEvent, FormEvent } from "react";
import {
  ApiError,
  checkQuota,
  clearSession,
  createFolder,
  getFolderListing,
  getProfile,
  getQuota,
  login,
  logout,
  register,
  resumeSession,
  uploadFiles,
  type FileItem,
  type FolderItem,
  type FolderListing,
  type StorageQuota,
  type UserProfile
} from "./api";
import { AUTH_MESSAGES, validateEmail, validatePassword } from "./utils/authValidation";

type AuthMode = "login" | "register";

const MAX_FILE_BYTES = 4 * 1024 * 1024 * 1024;

function App() {
  const [starting, setStarting] = useState(true);
  const [signedIn, setSignedIn] = useState(false);

  useEffect(() => {
    let active = true;
    resumeSession()
      .then((valid) => {
        if (active) setSignedIn(valid);
      })
      .finally(() => {
        if (active) setStarting(false);
      });
    return () => {
      active = false;
    };
  }, []);

  if (starting) {
    return <main className="boot-screen"><span className="spinner" />Подключаем хранилище…</main>;
  }

  return signedIn
    ? <Drive onSignOut={() => setSignedIn(false)} />
    : <AuthScreen onAuthenticated={() => setSignedIn(true)} />;
}

function AuthScreen({ onAuthenticated }: { onAuthenticated: () => void }) {
  const [mode, setMode] = useState<AuthMode>(
    () => window.location.hash === "#register" ? "register" : "login"
  );
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [emailError, setEmailError] = useState("");
  const [passwordError, setPasswordError] = useState("");
  const isRegister = mode === "register";

  useEffect(() => {
    function syncModeWithHash() {
      setMode(window.location.hash === "#register" ? "register" : "login");
      setError("");
      setEmailError("");
      setPasswordError("");
    }
    window.addEventListener("hashchange", syncModeWithHash);
    return () => window.removeEventListener("hashchange", syncModeWithHash);
  }, []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || !email.trim() || !password) return;
    if (isRegister) {
      const invalidEmail = validateEmail(email);
      const shortPassword = validatePassword(password);
      setEmailError(invalidEmail ?? "");
      setPasswordError(shortPassword ?? "");
      if (invalidEmail || shortPassword) return;
    }
    setBusy(true);
    setError("");
    try {
      if (isRegister) {
        await register(email.trim(), password, displayName);
      }
      await login(email.trim(), password);
      onAuthenticated();
    } catch (reason) {
      if (isRegister && reason instanceof ApiError && reason.code === "USER_ALREADY_EXISTS") {
        setError(AUTH_MESSAGES.USER_ALREADY_EXISTS);
      } else {
        setError(isRegister ? messageFor(reason) : loginMessageFor(reason));
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="auth-page">
      <section className="auth-card">
        <div className="brand brand-auth"><span className="brand-mark">☁</span><span>облако</span></div>
        <p className="eyebrow">{isRegister ? "ВАШЕ ПРОСТРАНСТВО" : "С ВОЗВРАЩЕНИЕМ"}</p>
        <h1>{isRegister ? "Создайте аккаунт" : "Войдите в хранилище"}</h1>
        <p className="muted">{isRegister ? "Сохраняйте важное в одном месте." : "Ваши файлы уже ждут вас."}</p>
        <form onSubmit={submit} className="auth-form" noValidate>
          {isRegister && (
            <label>
              Имя <span className="optional">необязательно</span>
              <input value={displayName} onChange={(event) => setDisplayName(event.target.value)} autoComplete="name" />
            </label>
          )}
          <label>
            Email
            <input
              type="email"
              value={email}
              onChange={(event) => {
                setEmail(event.target.value);
                setEmailError("");
                setError("");
              }}
              autoComplete="email"
              aria-invalid={Boolean(emailError)}
              aria-describedby={emailError ? "auth-email-error" : undefined}
            />
            {emailError && <span className="auth-field-error" id="auth-email-error" role="alert">{emailError}</span>}
          </label>
          <label>
            Пароль
            <input
              type="password"
              value={password}
              onChange={(event) => {
                setPassword(event.target.value);
                setPasswordError("");
                setError("");
              }}
              autoComplete={isRegister ? "new-password" : "current-password"}
              aria-invalid={Boolean(passwordError)}
              aria-describedby={passwordError ? "auth-password-error" : undefined}
            />
            {passwordError && <span className="auth-field-error" id="auth-password-error" role="alert">{passwordError}</span>}
          </label>
          {error && <Notice tone="error">{error}</Notice>}
          <button className="button button-primary button-wide" disabled={busy || !email || !password}>
            {busy ? "Подождите…" : isRegister ? "Зарегистрироваться" : "Войти"}
          </button>
        </form>
        <p className="auth-switch">
          {isRegister ? "Уже есть аккаунт?" : "Впервые здесь?"}{" "}
          <a
            href={isRegister ? "#login" : "#register"}
            className="text-button"
            onClick={() => {
              setError("");
              setEmailError("");
              setPasswordError("");
              setMode(isRegister ? "login" : "register");
            }}
          >
            {isRegister ? "Войти" : "Зарегистрироваться"}
          </a>
        </p>
      </section>
      <p className="auth-footnote">Локальная версия · Cloud Storage</p>
    </main>
  );
}

function Drive({ onSignOut }: { onSignOut: () => void }) {
  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [quota, setQuota] = useState<StorageQuota | null>(null);
  const [listing, setListing] = useState<FolderListing | null>(null);
  const [breadcrumbs, setBreadcrumbs] = useState<FolderItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [folderName, setFolderName] = useState("");
  const [showFolderForm, setShowFolderForm] = useState(false);
  const [notice, setNotice] = useState<{ text: string; tone: "error" | "success" } | null>(null);
  const currentFolder = breadcrumbs.at(-1) ?? null;

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const [nextListing, nextQuota, nextProfile] = await Promise.all([
        getFolderListing(currentFolder?.id ?? null),
        getQuota(),
        getProfile()
      ]);
      setListing(nextListing);
      setQuota(nextQuota);
      setProfile(nextProfile);
    } catch (reason) {
      setNotice({ text: messageFor(reason), tone: "error" });
      if (reason instanceof ApiError && reason.status === 401) {
        clearSession();
        onSignOut();
      }
    } finally {
      setLoading(false);
    }
  }, [currentFolder?.id, onSignOut]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const quotaPercent = useMemo(
    () => Math.min(100, Math.max(0, quota?.usagePercentage ?? 0)),
    [quota]
  );

  async function submitFolder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setNotice(null);
    try {
      await createFolder(folderName, currentFolder?.id ?? null);
      setFolderName("");
      setShowFolderForm(false);
      setNotice({ text: "Папка создана", tone: "success" });
      await loadData();
    } catch (reason) {
      setNotice({ text: messageFor(reason), tone: "error" });
    } finally {
      setBusy(false);
    }
  }

  async function handleUpload(event: ChangeEvent<HTMLInputElement>) {
    const selected = Array.from(event.target.files ?? []);
    event.target.value = "";
    if (!selected.length) return;
    setBusy(true);
    setNotice(null);
    try {
      const oversized = selected.find((file) => file.size > MAX_FILE_BYTES);
      if (oversized) throw new Error(`Файл «${oversized.name}» превышает лимит 4 ГБ`);
      const totalBytes = selected.reduce((total, file) => total + file.size, 0);
      await checkQuota(totalBytes);
      await uploadFiles(selected, currentFolder?.id ?? null);
      setNotice({
        text: selected.length === 1 ? "Файл загружен" : `Загружено файлов: ${selected.length}`,
        tone: "success"
      });
      await loadData();
    } catch (reason) {
      setNotice({ text: messageFor(reason), tone: "error" });
    } finally {
      setBusy(false);
    }
  }

  async function handleSignOut() {
    try {
      await logout();
    } catch (reason) {
      setNotice({ text: messageFor(reason), tone: "error" });
    } finally {
      onSignOut();
    }
  }

  function navigateTo(index: number) {
    setBreadcrumbs((current) => current.slice(0, index + 1));
  }

  return (
    <div className="drive-shell">
      <aside className="sidebar">
        <div className="brand"><span className="brand-mark">☁</span><span>облако</span></div>
        <div className="side-label">РАБОЧЕЕ ПРОСТРАНСТВО</div>
        <button className="nav-item nav-active"><span className="nav-icon">▦</span>Мои файлы</button>
        <div className="sidebar-spacer" />
        <div className="quota-card">
          <div className="quota-heading"><span>Хранилище</span><span>◫</span></div>
          <div className="quota-value">
            {formatBytes(quota?.storageUsedBytes ?? 0)} <span>из {formatQuota(quota?.storageLimitBytes ?? 0)}</span>
          </div>
          <div className="progress-track"><div className="progress-fill" style={{ width: `${quotaPercent}%` }} /></div>
          <div className="quota-caption">{quotaPercent.toFixed(1)}% использовано</div>
        </div>
        <div className="sidebar-profile">
          <div className="avatar">{(profile?.displayName || profile?.email || "П").slice(0, 1).toUpperCase()}</div>
          <div className="profile-text">
            <strong>{profile?.displayName || "Пользователь"}</strong>
            <span>{profile?.email}</span>
          </div>
          <button className="icon-button signout-button" title="Выйти" onClick={handleSignOut}>↪</button>
        </div>
      </aside>

      <main className="main-panel">
        <header className="topbar">
          <div className="mobile-brand"><span className="brand-mark">☁</span> облако</div>
          <div className="topbar-caption">Личное пространство</div>
          <button className="button button-quiet mobile-signout" onClick={handleSignOut}>Выйти</button>
        </header>
        <section className="content">
          <div className="page-heading">
            <div>
              <p className="eyebrow">ВАША БИБЛИОТЕКА</p>
              <h1>{currentFolder?.folderName ?? "Мои файлы"}</h1>
              <p className="muted">Управляйте файлами и папками в одном месте.</p>
            </div>
            <div className="actions">
              <button
                className="button button-secondary"
                onClick={() => setShowFolderForm((shown) => !shown)}
                disabled={busy}
              >
                <span className="button-icon">＋</span> Новая папка
              </button>
              <label className={`button button-primary upload-button ${busy ? "is-disabled" : ""}`}>
                <span className="button-icon">↑</span> {busy ? "Загрузка…" : "Загрузить"}
                <input type="file" multiple hidden disabled={busy} onChange={handleUpload} />
              </label>
            </div>
          </div>

          <div className="breadcrumb">
            <button onClick={() => setBreadcrumbs([])}>Мои файлы</button>
            {breadcrumbs.map((folder, index) => (
              <span className="breadcrumb-part" key={folder.id}>
                <span className="crumb-chevron">/</span>
                {index === breadcrumbs.length - 1
                  ? <span className="crumb-current">{folder.folderName}</span>
                  : <button onClick={() => navigateTo(index)}>{folder.folderName}</button>}
              </span>
            ))}
          </div>

          {showFolderForm && (
            <form className="folder-form" onSubmit={submitFolder}>
              <div className="folder-form-copy">
                <span className="folder-form-icon">▰</span>
                <div><strong>Создать папку</strong><span>Добавьте папку в текущую директорию</span></div>
              </div>
              <input
                autoFocus
                maxLength={255}
                placeholder="Название папки"
                value={folderName}
                onChange={(event) => setFolderName(event.target.value)}
                required
              />
              <button className="button button-primary" disabled={busy || !folderName.trim()}>Создать</button>
              <button type="button" className="button button-quiet" onClick={() => setShowFolderForm(false)}>Отмена</button>
            </form>
          )}

          {notice && <Notice tone={notice.tone} onClose={() => setNotice(null)}>{notice.text}</Notice>}

          <div className="list-heading">
            <div><h2>Содержимое</h2><span>{(listing?.totalFolders ?? 0) + (listing?.totalFiles ?? 0)} объекта</span></div>
            <button className="icon-button refresh-button" title="Обновить" onClick={() => void loadData()}>↻</button>
          </div>

          {loading ? (
            <div className="loading-state"><span className="spinner" />Загружаем файлы…</div>
          ) : !listing || (!listing.folders.length && !listing.files.length) ? (
            <div className="empty-state">
              <div className="empty-illustration">▱</div>
              <h3>Здесь пока пусто</h3>
              <p>Создайте папку или загрузите файлы, чтобы начать.</p>
              <button className="button button-primary" onClick={() => setShowFolderForm(true)}>＋ Создать папку</button>
            </div>
          ) : (
            <div className="file-table">
              <div className="table-head"><span>Название</span><span>Тип</span><span>Размер</span><span>Изменён</span></div>
              {listing.folders.map((folder) => (
                <button className="file-row folder-row" key={folder.id} onClick={() => setBreadcrumbs((items) => [...items, folder])}>
                  <span className="file-name-cell"><span className="file-icon folder-icon">▰</span><span className="file-name">{folder.folderName}</span></span>
                  <span className="file-type">Папка</span><span className="file-size">—</span><span className="file-date">{formatDate(folder.updatedAt)}</span>
                </button>
              ))}
              {listing.files.map((file) => <FileRow file={file} key={file.id} />)}
            </div>
          )}

          <footer className="page-footer">
            <span>Cloud Storage · локальная версия</span>
            <span>API <i className="status-dot" /> подключён</span>
          </footer>
        </section>
      </main>
    </div>
  );
}

function FileRow({ file }: { file: FileItem }) {
  const extension = file.fileExtension ? `.${file.fileExtension}` : "";
  const icon = file.mimeType.startsWith("image/") ? "▧" : file.mimeType.startsWith("video/") ? "▷" : "▤";
  return (
    <div className="file-row">
      <span className="file-name-cell">
        <span className={`file-icon ${file.mimeType.startsWith("image/") ? "image-icon" : "document-icon"}`}>{icon}</span>
        <span className="file-name">{file.fileName}{extension}</span>
      </span>
      <span className="file-type">{file.mimeType}</span>
      <span className="file-size">{formatBytes(file.fileSizeBytes)}</span>
      <span className="file-date">{formatDate(file.updatedAt)}</span>
    </div>
  );
}

function Notice({
  tone,
  children,
  onClose
}: {
  tone: "error" | "success";
  children: string;
  onClose?: () => void;
}) {
  return (
    <div className={`notice notice-${tone}`} role={tone === "error" ? "alert" : "status"}>
      <span>{tone === "error" ? "!" : "✓"}</span>
      <p>{children}</p>
      {onClose && <button className="icon-button" aria-label="Закрыть сообщение" onClick={onClose}>×</button>}
    </div>
  );
}

function messageFor(reason: unknown): string {
  if (reason instanceof ApiError) {
    if (reason.status === 401) return "Сессия завершена. Войдите в аккаунт снова.";
    return reason.message;
  }
  if (reason instanceof Error) return reason.message;
  return "Не удалось выполнить операцию. Попробуйте ещё раз.";
}

function loginMessageFor(reason: unknown): string {
  if (
    reason instanceof ApiError
    && (reason.code === "INVALID_CREDENTIALS" || reason.status === 401)
  ) {
    return AUTH_MESSAGES.INVALID_CREDENTIALS;
  }
  return messageFor(reason);
}

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} Б`;
  const units = ["КБ", "МБ", "ГБ", "ТБ"];
  let value = bytes;
  let unitIndex = -1;
  do {
    value /= 1024;
    unitIndex += 1;
  } while (value >= 1024 && unitIndex < units.length - 1);
  return `${value.toLocaleString("ru-RU", { maximumFractionDigits: 1 })} ${units[unitIndex]}`;
}

function formatQuota(bytes: number): string {
  if (!bytes) return "—";
  const gib = bytes / (1024 ** 3);
  return `${gib.toLocaleString("ru-RU", { maximumFractionDigits: 1 })} ГБ`;
}

function formatDate(value: string): string {
  return new Intl.DateTimeFormat("ru-RU", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit"
  }).format(new Date(value)).replace(", ", " ");
}

export default App;
