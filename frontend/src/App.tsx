import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { ChangeEvent, DragEvent, FormEvent, MouseEvent } from "react";
import {
  ApiError,
  checkQuota,
  clearSession,
  copyObjects,
  createFolder,
  getFolderListing,
  getProfile,
  getObjectProperties,
  getQuota,
  login,
  logout,
  moveObjects,
  moveToTrash,
  downloadObjects,
  register,
  resumeSession,
  uploadFiles,
  type FileCategory,
  type FileItem,
  type FolderItem,
  type FolderListing,
  type MoveConflictResolution,
  type ObjectType,
  type SearchResult,
  type StorageQuota,
  type UploadResolution,
  type UserProfile
} from "./api";
import Modal from "./components/Modal";
import { validateName, nameErrorMessage } from "./utils/nameValidator";
import SearchPanel from "./components/SearchPanel";
import type { SearchScope } from "./components/SearchFilters";
import SearchResults from "./components/SearchResults";
import useSearch from "./hooks/useSearch";
import { formatDateTime, formatFileType, formatSize } from "./utils/format";
import useObjectActions from "./hooks/useObjectActions";
import FolderPickerDialog from "./components/FolderPickerDialog";
import MoveConflictDialog from "./components/MoveConflictDialog";
import DeleteDialog from "./components/DeleteDialog";
import FilePreviewDialog from "./components/FilePreviewDialog";
import UploadConflictDialog, { type UploadConflictChoice } from "./components/UploadConflictDialog";
import TrashPage from "./components/TrashPage";
import { toObjectRef } from "./utils/objectModel";
import { advanceMoveConflict, type MoveConflictFlow } from "./utils/moveConflicts";
import { AUTH_MESSAGES, validateEmail, validatePassword } from "./utils/authValidation";

type AuthMode = "login" | "register";
type DriveObject = FileItem | FolderItem;

interface UploadConflict {
  fileName: string;
  conflictingType: "FILE" | "FOLDER" | "SELECTION";
}

interface UploadPlan {
  files: File[];
  resolutions: UploadResolution[];
}

const MAX_FILE_BYTES = 4 * 1024 * 1024 * 1024;
const OBJECTS_DRAG_TYPE = "application/x-cloud-storage-objects";

function App() {
  const [starting, setStarting] = useState(true);
  const [signedIn, setSignedIn] = useState(false);

  const showLogin = useCallback(() => {
    window.history.replaceState(window.history.state, "", "#login");
    setSignedIn(false);
  }, []);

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
    ? <Drive onSignOut={showLogin} />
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
          <button className="button button-primary button-wide" disabled={busy || !email.trim() || !password}>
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
  const [selectedObjects, setSelectedObjects] = useState<DriveObject[]>([]);
  const [showMoveDialog, setShowMoveDialog] = useState(false);
  const [showCopyDialog, setShowCopyDialog] = useState(false);
  const [deleteTargets, setDeleteTargets] = useState<DriveObject[]>([]);
  const [moveConflictFlow, setMoveConflictFlow] = useState<MoveConflictFlow | null>(null);
  const [tooLarge, setTooLarge] = useState(false);
  const [transfers, setTransfers] = useState<{ file: File; bytes: number }[]>([]);
  const [uploadConflict, setUploadConflict] = useState<UploadConflict | null>(null);
  const pendingUploadChoice = useRef<((choice: UploadConflictChoice | null) => void) | null>(null);
  const [view, setView] = useState<"files" | "trash">("files");
  const [searchQuery, setSearchQuery] = useState("");
  const [searchCategory, setSearchCategory] = useState<FileCategory | null>(null);
  const [searchScope, setSearchScope] = useState<SearchScope>("all");
  const [searchRevision, setSearchRevision] = useState(0);
  const [openingSearchResult, setOpeningSearchResult] = useState<SearchResult | null>(null);
  const searchNavigation = useRef<AbortController | null>(null);
  const [previewFile, setPreviewFile] = useState<FileItem | null>(null);
  const currentFolder = breadcrumbs.at(-1) ?? null;
  const searching = Boolean(searchQuery.trim());
  const search = useSearch({
    query: view === "files" ? searchQuery : "",
    category: searchCategory,
    folderId: searchScope === "folder" ? currentFolder?.id ?? null : null,
    revision: searchRevision,
    onUnauthorized: () => {
      clearSession();
      onSignOut();
    }
  });
  const activeMoveConflict = moveConflictFlow?.conflicts[0] ?? null;

  const currentId = useRef<string | null>(null);
  currentId.current = currentFolder?.id ?? null;
  const loadNumber = useRef(0);
  const loadData = useCallback(async ({ afterMissing = false } = {}) => {
    const number = ++loadNumber.current;
    const folderId = currentId.current;
    const obsolete = () => number !== loadNumber.current || folderId !== currentId.current;
    setLoading(true);
    try {
      const [nextListing, nextQuota, nextProfile] = await Promise.all([
        getFolderListing(folderId),
        getQuota(),
        getProfile()
      ]);
      if (obsolete()) return;
      setListing(nextListing);
      setSelectedObjects(selection => {
        const available = [...nextListing.folders, ...nextListing.files];
        const keys = new Set(selection.map(objectKey));
        return available.filter(item => keys.has(objectKey(item)));
      });
      setQuota(nextQuota);
      setProfile(nextProfile);
      setSearchRevision((revision) => revision + 1);
    } catch (reason) {
      if (obsolete()) return;
      if (reason instanceof ApiError && reason.status === 404 && folderId) {
        setBreadcrumbs([]);
        setSelectedObjects([]);
        // Keep the operation's error while recovering from a deleted parent.
        if (afterMissing) return;
      }
      setNotice({ text: messageFor(reason), tone: "error" });
      if (reason instanceof ApiError && reason.status === 401) {
        clearSession();
        onSignOut();
      }
    } finally {
      if (!obsolete()) setLoading(false);
    }
  }, [onSignOut]);

  useEffect(() => {
    void loadData();
  }, [loadData, currentFolder?.id]);

  function handleMissing(reason: unknown) {
    if (!(reason instanceof ApiError) || reason.status !== 404) return;
    setSelectedObjects([]);
    setNotice({ text: messageFor(reason), tone: "error" });
    return loadData({ afterMissing: true });
  }

  useEffect(() => () => searchNavigation.current?.abort(), []);
  useEffect(() => () => pendingUploadChoice.current?.(null), []);

  const quotaPercent = useMemo(
    () => Math.min(100, Math.max(0, quota?.usagePercentage ?? 0)),
    [quota]
  );

  async function submitFolder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const error = nameErrorMessage(validateName(folderName));
    if (error) {
      setNotice({ text: error, tone: "error" });
      return;
    }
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
      handleMissing(reason);
    } finally {
      setBusy(false);
    }
  }

  async function handleUpload(event: ChangeEvent<HTMLInputElement>) {
    const selected = Array.from(event.target.files ?? []);
    event.target.value = "";
    if (!selected.length || busy) return;
    setBusy(true);
    setNotice(null);
    const parentId = currentFolder?.id ?? null;
    try {
      if (selected.some(file => file.size > MAX_FILE_BYTES)) {
        setTooLarge(true);
        return;
      }
      await checkQuota(selected.reduce((sum, file) => sum + file.size, 0));
      for (let attempt = 0; ; attempt++) {
        const plan = await planUpload(selected, parentId);
        if (!plan) return;
        if (!plan.files.length) {
          setNotice({ text: "Все выбранные файлы пропущены", tone: "success" });
          return;
        }
        try {
          const hasResolutions = plan.resolutions.some(({ action }) => action !== "CREATE");
          const update = (bytes: number[]) =>
            setTransfers(plan.files.map((file, i) => ({ file, bytes: bytes[i] ?? 0 })));
          update([]);
          await uploadFiles(plan.files, parentId, hasResolutions ? plan.resolutions : undefined, update);
        } catch (reason) {
          setTransfers([]);
          if (attempt === 0 && reason instanceof ApiError && reason.code === "NAME_CONFLICT") continue;
          throw reason;
        }
        const skipped = selected.length - plan.files.length;
        const uploaded = plan.files.length === 1 ? "Файл загружен" : `Загружено файлов: ${plan.files.length}`;
        setNotice({ text: skipped ? `${uploaded}. Пропущено: ${skipped}` : uploaded, tone: "success" });
        await loadData();
        return;
      }
    } catch (reason) {
      if (reason instanceof ApiError && reason.code === "FILE_TOO_LARGE") setTooLarge(true);
      else setNotice({ text: messageFor(reason), tone: "error" });
      handleMissing(reason);
    } finally {
      setTransfers([]);
      setBusy(false);
    }
  }

  async function planUpload(files: File[], parentId: string | null): Promise<UploadPlan | null> {
    const destination = await getFolderListing(parentId);
    const existing = new Map(
      destination.files.map((file) => [uploadNameKey(file.fullPath.split("/").at(-1) ?? file.fileName), file])
    );
    const folderNames = new Set(destination.folders.map((folder) => uploadNameKey(folder.folderName)));
    const claimedNames = new Set<string>();
    const plan: UploadPlan = { files: [], resolutions: [] };
    for (const file of files) {
      const key = uploadNameKey(file.name);
      const replaced = existing.get(key);
      const folderConflict = folderNames.has(key);
      const selectionConflict = claimedNames.has(key);
      let resolution: UploadResolution = { action: "CREATE" };
      if (replaced || folderConflict || selectionConflict) {
        const choice = await new Promise<UploadConflictChoice | null>((resolve) => {
          pendingUploadChoice.current = resolve;
          setUploadConflict({
            fileName: file.name,
            conflictingType: selectionConflict ? "SELECTION" : folderConflict ? "FOLDER" : "FILE"
          });
        });
        if (choice === null) return null;
        if (choice === "SKIP") continue;
        resolution = choice === "REPLACE" && replaced
          ? { action: "REPLACE", replaceFileId: replaced.id }
          : { action: "COPY" };
      }

      if (resolution.action !== "COPY") claimedNames.add(key);
      plan.files.push(file);
      plan.resolutions.push(resolution);
    }
    return plan;
  }

  function resolveUploadConflict(choice: UploadConflictChoice | null) {
    const resolve = pendingUploadChoice.current;
    pendingUploadChoice.current = null;
    setUploadConflict(null);
    resolve?.(choice);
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
    cancelSearchNavigation();
    setSelectedObjects([]);
    setBreadcrumbs((current) => current.slice(0, index + 1));
  }

  function cancelSearchNavigation() {
    searchNavigation.current?.abort();
    searchNavigation.current = null;
    setOpeningSearchResult(null);
  }

  async function openSearchFolder(result: SearchResult) {
    if (searchNavigation.current) return;

    const controller = new AbortController();
    searchNavigation.current = controller;
    setOpeningSearchResult(result);
    setNotice(null);
    try {
      const latest = await getObjectProperties(result.type, result.id);
      if (controller.signal.aborted) return;
      const path: FolderItem[] = [];
      const parentPath = latest.fullPath.slice(0, latest.fullPath.lastIndexOf("/"));
      let parentId: string | null = null;
      for (const name of parentPath.split("/").filter(Boolean)) {
        const { folders } = await getFolderListing(parentId, controller.signal);
        const folder = folders.find(item => item.folderName === name);
        if (!folder) throw new Error("Папка не найдена. Обновите результаты поиска.");
        path.push(folder);
        parentId = folder.id;
      }
      if (controller.signal.aborted) return;
      if (parentId === (currentFolder?.id ?? null)) {
        void loadData();
      } else {
        setLoading(true);
      }
      setBreadcrumbs(path);
      setSelectedObjects([]);
      setSearchQuery("");
    } catch (reason) {
      if (controller.signal.aborted) return;
      if (reason instanceof ApiError && reason.status === 401) {
        clearSession();
        onSignOut();
      } else {
        setNotice({ text: messageFor(reason), tone: "error" });
        setSearchRevision((revision) => revision + 1);
      }
    } finally {
      if (searchNavigation.current === controller) cancelSearchNavigation();
    }
  }

  function selectObject(item: DriveObject, additive: boolean) {
    const key = objectKey(item);
    setSelectedObjects((current) => {
      if (!additive) return [item];
      return current.some((selected) => objectKey(selected) === key)
        ? current.filter((selected) => objectKey(selected) !== key)
        : [...current, item];
    });
  }

  function openMoveDialog(item?: DriveObject) {
    if (item && !selectedObjects.some((selected) => objectKey(selected) === objectKey(item))) {
      setSelectedObjects([item]);
    }
    setShowCopyDialog(false);
    setShowMoveDialog(true);
  }

  function openCopyDialog(item?: DriveObject) {
    if (item && !selectedObjects.some((selected) => objectKey(selected) === objectKey(item))) {
      setSelectedObjects([item]);
    }
    setShowMoveDialog(false);
    setShowCopyDialog(true);
  }

  function download(item?: DriveObject) {
    const inSelection = !item
      || selectedObjects.some((selected) => objectKey(selected) === objectKey(item));
    return downloadTargets(inSelection ? selectedObjects : [item]);
  }

  async function downloadTargets(targets: DriveObject[]) {
    setBusy(true);
    setNotice(null);
    try {
      await downloadObjects(targets.map((target) => ({
        ...toObjectRef(target),
        name: "folderName" in target
          ? target.folderName
          : [target.fileName, target.fileExtension].filter(Boolean).join(".")
      })));
    } catch (reason) {
      setNotice({ text: messageFor(reason), tone: "error" });
      handleMissing(reason);
    } finally {
      setBusy(false);
    }
  }

  function openDeleteDialog(item?: DriveObject) {
    const inSelection = !item
      || selectedObjects.some((selected) => objectKey(selected) === objectKey(item));
    const targets = inSelection ? selectedObjects : [item];
    setSelectedObjects(targets);
    setDeleteTargets(targets);
  }

  async function confirmDelete() {
    const targets = deleteTargets;
    setDeleteTargets([]);
    setBusy(true);
    setNotice(null);
    try {
      await moveToTrash(targets.map((item) => toObjectRef(item)));
      setSelectedObjects([]);
      setNotice({
        text: targets.length === 1
          ? "Объект перемещён в корзину"
          : `Перемещено в корзину объектов: ${targets.length}`,
        tone: "success"
      });
      await loadData();
    } catch (reason) {
      setNotice({ text: messageFor(reason), tone: "error" });
      handleMissing(reason);
    } finally {
      setBusy(false);
    }
  }

  async function moveToFolder(items: DriveObject[], targetFolderId: string | null) {
    const moving = items;
    setShowMoveDialog(false);
    if (!moving.length) {
      setSelectedObjects([]);
      setNotice({ text: "Объекты уже находятся в выбранной папке", tone: "success" });
      return;
    }

    setBusy(true);
    setNotice(null);
    try {
      const response = await moveObjects(
        moving.map((item) => {
          const { type, id } = toObjectRef(item);
          return { type, id };
        }),
        targetFolderId
      );
      const statuses = new Map(
        response.results.map((result) => [`${result.type}:${result.id}`, result.status])
      );
      const conflicts = moving.filter((item) => statuses.get(objectKey(item)) === "CONFLICT");
      const counts = {
        moved: response.results.filter((result) => result.status === "MOVED").length,
        unchanged: response.results.filter((result) => result.status === "UNCHANGED").length,
        skipped: response.results.filter((result) => result.status === "SKIPPED").length
      };
      setSelectedObjects([]);
      if (conflicts.length) {
        setMoveConflictFlow({
          targetFolderId,
          conflicts,
          ...counts,
          replaceUnavailable: false,
          message: ""
        });
      } else {
        setMoveConflictFlow(null);
        setNotice({ text: moveSummary(counts), tone: "success" });
        await loadData();
      }
    } catch (reason) {
      if (reason instanceof ApiError && reason.status === 404) {
        setMoveConflictFlow(null);
        await handleMissing(reason);
        return;
      }
      setNotice({ text: messageFor(reason), tone: "error" });
    } finally {
      setBusy(false);
    }
  }

  async function copyToFolder(items: DriveObject[], targetFolderId: string | null) {
    setShowCopyDialog(false);
    if (!items.length) return;

    setBusy(true);
    setNotice(null);
    try {
      const response = await copyObjects(
        items.map((item) => {
          const { type, id } = toObjectRef(item);
          return { type, id };
        }),
        targetFolderId
      );
      setSelectedObjects([]);
      setNotice({
        text: response.results.length === 1
          ? "Объект скопирован"
          : `Скопировано объектов: ${response.results.length}`,
        tone: "success"
      });
      await loadData();
    } catch (reason) {
      setNotice({ text: copyErrorMessage(reason), tone: "error" });
      handleMissing(reason);
    } finally {
      setBusy(false);
    }
  }

  async function resolveMoveConflict(
    resolution: MoveConflictResolution,
    newName?: string
  ) {
    const flow = moveConflictFlow;
    const item = flow?.conflicts[0];
    if (!flow || !item || busy) return;

    const object = toObjectRef(item);
    setBusy(true);
    setMoveConflictFlow({ ...flow, message: "" });
    try {
      const response = await moveObjects([{
        type: object.type,
        id: object.id,
        resolution,
        ...(newName === undefined ? {} : { newName })
      }], flow.targetFolderId);
      const result = response.results[0];
      if (!result) {
        throw new Error("Сервер не вернул результат для конфликтующего объекта");
      }

      if (result.status === "CONFLICT") {
        const replaceUnavailable = resolution === "REPLACE";
        setMoveConflictFlow({
          ...flow,
          replaceUnavailable: flow.replaceUnavailable || replaceUnavailable,
          message: replaceUnavailable
            ? "Не удалось заменить объект в папке назначения. Выберите «Пропустить» или «Переименовать»."
            : "Это название уже занято в папке назначения. Укажите другое."
        });
        return;
      }

      const nextFlow = advanceMoveConflict(flow, result.status);
      if (nextFlow.conflicts.length) {
        setMoveConflictFlow(nextFlow);
        return;
      }

      setMoveConflictFlow(null);
      setNotice({ text: moveSummary(nextFlow), tone: "success" });
      await loadData();
    } catch (reason) {
      if (reason instanceof ApiError && reason.status === 404) {
        const nextFlow = advanceMoveConflict(flow, reason);
        if (nextFlow.conflicts.length) {
          setMoveConflictFlow(nextFlow);
          await loadData({ afterMissing: true });
        } else {
          setMoveConflictFlow(null);
          await handleMissing(reason);
        }
        return;
      }
      setMoveConflictFlow({ ...flow, message: messageFor(reason) });
    } finally {
      setBusy(false);
    }
  }

  function cancelMoveConflicts() {
    const flow = moveConflictFlow;
    if (!flow || busy) return;
    setMoveConflictFlow(null);
    setSelectedObjects([]);
    setNotice({
      text: `Перемещение остановлено. ${moveSummary(flow)}. Конфликтующие объекты оставлены на месте: ${flow.conflicts.length}.`,
      tone: "error"
    });
    void loadData();
  }

  function clearMoveConflictMessage() {
    setMoveConflictFlow((current) => current ? { ...current, message: "" } : current);
  }

  function startDragging(event: DragEvent<HTMLDivElement>, item: DriveObject) {
    const items = selectedObjects.some((selected) => objectKey(selected) === objectKey(item))
      ? selectedObjects
      : [item];
    event.dataTransfer.effectAllowed = "move";
    event.dataTransfer.setData(
      OBJECTS_DRAG_TYPE,
      JSON.stringify(items.map((selected) => {
        const { type, id } = toObjectRef(selected);
        return { type, id };
      }))
    );
  }

  function dropOnFolder(event: DragEvent<HTMLDivElement>, folder: FolderItem) {
    event.preventDefault();
    const payload = event.dataTransfer.getData(OBJECTS_DRAG_TYPE);
    if (!payload || !listing) return;

    let references: Array<{ type: ObjectType; id: string }>;
    try {
      const parsed: unknown = JSON.parse(payload);
      if (!Array.isArray(parsed) || !parsed.every(isObjectReference)) {
        throw new Error("Некорректный список объектов");
      }
      references = parsed;
    } catch {
      setNotice({ text: "Не удалось переместить выбранные объекты", tone: "error" });
      return;
    }

    const available: DriveObject[] = [...listing.folders, ...listing.files];
    const draggedObjects = references
      .map((reference) => available.find((item) => {
        const object = toObjectRef(item);
        return object.type === reference.type && object.id === reference.id;
      }))
      .filter((item): item is DriveObject => item !== undefined);
    if (draggedObjects.length) void moveToFolder(draggedObjects, folder.id);
  }

  function switchView(next: "files" | "trash") {
    cancelSearchNavigation();
    setSelectedObjects([]);
    setNotice(null);
    setView(next);
  }

  return (
    <div className="drive-shell">
      <aside className="sidebar">
        <div className="brand"><span className="brand-mark">☁</span><span>облако</span></div>
        <div className="side-label">РАБОЧЕЕ ПРОСТРАНСТВО</div>
        <button
          className={`nav-item ${view === "files" ? "nav-active" : ""}`}
          onClick={() => switchView("files")}
        >
          <span className="nav-icon">▦</span>Мои файлы
        </button>
        <button
          className={`nav-item ${view === "trash" ? "nav-active" : ""}`}
          onClick={() => switchView("trash")}
        >
          <span className="nav-icon">🗑</span>Корзина
        </button>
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
          <button
            className="button button-quiet mobile-signout"
            onClick={() => switchView(view === "files" ? "trash" : "files")}
          >
            {view === "files" ? "Корзина" : "Мои файлы"}
          </button>
          <button className="button button-quiet mobile-signout" onClick={handleSignOut}>Выйти</button>
        </header>
        <section className="content">
          {view === "trash" ? <TrashPage onChanged={() => void loadData()} /> : (<>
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
                <span className="button-icon">＋</span> Создать папку
              </button>
              <label className={`button button-primary upload-button ${busy ? "is-disabled" : ""}`}>
                <span className="button-icon">↑</span> {busy ? "Загрузка…" : "Загрузить"}
                <input type="file" multiple hidden disabled={busy} onChange={handleUpload} />
              </label>
            </div>
          </div>

          <div className="breadcrumb">
            <button onClick={() => navigateTo(-1)}>Мои файлы</button>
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
                placeholder="Название папки"
                value={folderName}
                onChange={(event) => setFolderName(event.target.value)}
              />
              <button className="button button-primary" disabled={busy}>Создать</button>
              <button type="button" className="button button-quiet" onClick={() => setShowFolderForm(false)}>Отмена</button>
            </form>
          )}

          {tooLarge && (
            <Modal title="Размер файла превышает 4 ГБ" onClose={() => setTooLarge(false)}>
              <button className="button button-primary" onClick={() => setTooLarge(false)}>Закрыть</button>
            </Modal>
          )}
          {transfers.length > 0 && (
            <section aria-label="Ход загрузки">
              {transfers.map(({ file, bytes }, index) => (
                <div className="notice" key={index}>
                  <p style={{ overflowWrap: "anywhere" }}>{file.name}</p>
                  <progress aria-label={file.name} value={bytes} max={file.size || 1} />
                  <small>{bytes === file.size ? "Сохранение…" : Math.floor(100 * bytes / file.size) + "%"}</small>
                </div>
              ))}
            </section>
          )}
          {notice && <Notice tone={notice.tone} onClose={() => setNotice(null)}>{notice.text}</Notice>}

          <SearchPanel
            query={searchQuery}
            category={searchCategory}
            scope={searchScope}
            onQueryChange={(query) => {
              cancelSearchNavigation();
              setSearchQuery(query);
            }}
            onCategoryChange={(category) => {
              cancelSearchNavigation();
              setSearchCategory(category);
            }}
            onScopeChange={(scope) => {
              cancelSearchNavigation();
              setSearchScope(scope);
            }}
          />

          <div className="list-heading">
            <div>
              <h2>{searching ? "Результаты поиска" : "Содержимое"}</h2>
              {searching && search.status === "ready" && (
                <span aria-live="polite">Найдено: {search.results.length}</span>
              )}
              {!searching && <span>{(listing?.totalFolders ?? 0) + (listing?.totalFiles ?? 0)} объекта</span>}
            </div>
            <div className="list-actions">
              {!searching && !!(listing?.folders.length || listing?.files.length) && (
                <button
                  type="button"
                  className="button button-quiet"
                  onClick={() => setSelectedObjects([...listing.folders, ...listing.files])}
                >
                  Выделить всё
                </button>
              )}
              {!searching && !!selectedObjects.length && (
                <>
                  <span className="selection-count">Выбрано: {selectedObjects.length}</span>
                  <button type="button" className="button button-secondary" onClick={() => openMoveDialog()}>
                    Переместить
                  </button>
                  <button type="button" className="button button-secondary" onClick={() => openCopyDialog()}>
                    Копировать
                  </button>
                  <button
                    type="button"
                    className="button button-secondary"
                    disabled={busy}
                    onClick={() => void download()}
                  >
                    Скачать
                  </button>
                  <button
                    type="button"
                    className="button button-secondary"
                    disabled={busy}
                    onClick={() => openDeleteDialog()}
                  >
                    Удалить
                  </button>
                  <button
                    type="button"
                    className="button button-quiet"
                    onClick={() => setSelectedObjects([])}
                  >
                    Снять выделение
                  </button>
                </>
              )}
              <button className="icon-button refresh-button" title="Обновить" onClick={() => void loadData()}>↻</button>
            </div>
          </div>

          {searching ? (
            <SearchResults
              query={searchQuery}
              state={search}
              errorText={messageFor(search.error)}
              openingResult={openingSearchResult}
              onOpenFolder={(result) => void openSearchFolder(result)}
            />
          ) : loading ? (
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
                <FolderRow
                  folder={folder}
                  key={folder.id}
                  selected={selectedObjects.some((item) => objectKey(item) === objectKey(folder))}
                  onSelect={(additive) => selectObject(folder, additive)}
                  onOpen={() => {
                    setSelectedObjects([]);
                    setBreadcrumbs((items) => [...items, folder]);
                  }}
                  onMove={() => openMoveDialog(folder)}
                  onCopy={() => openCopyDialog(folder)}
                  onDelete={() => openDeleteDialog(folder)}
                  onDownload={() => void download(folder)}
                  onDragStart={startDragging}
                  onDrop={dropOnFolder}
                  onChanged={() => void loadData()}
                  onMissing={handleMissing}
                />
              ))}
              {listing.files.map((file) => (
                <FileRow
                  file={file}
                  key={file.id}
                  selected={selectedObjects.some((item) => objectKey(item) === objectKey(file))}
                  onSelect={(additive) => selectObject(file, additive)}
                  onMove={() => openMoveDialog(file)}
                  onCopy={() => openCopyDialog(file)}
                  onDelete={() => openDeleteDialog(file)}
                  onDownload={() => void download(file)}
                  onPreview={() => setPreviewFile(file)}
                  onDragStart={startDragging}
                  onChanged={() => void loadData()}
                  onMissing={handleMissing}
                />
              ))}
            </div>
          )}

          {showMoveDialog && (
            <FolderPickerDialog
              onClose={() => setShowMoveDialog(false)}
              onSelect={(targetFolderId) => void moveToFolder(selectedObjects, targetFolderId)}
            />
          )}
          {showCopyDialog && (
            <FolderPickerDialog
              operation="copy"
              onClose={() => setShowCopyDialog(false)}
              onSelect={(targetFolderId) => void copyToFolder(selectedObjects, targetFolderId)}
            />
          )}
          {previewFile && (
            <FilePreviewDialog
              key={previewFile.id}
              file={previewFile}
              onClose={() => setPreviewFile(null)}
              onMissing={handleMissing}
              onDownload={() => {
                setPreviewFile(null);
                void downloadTargets([previewFile]);
              }}
            />
          )}
          {!!deleteTargets.length && (
            <DeleteDialog
              count={deleteTargets.length}
              name={"folderName" in deleteTargets[0]
                ? deleteTargets[0].folderName
                : deleteTargets[0].fileName}
              onCancel={() => setDeleteTargets([])}
              onConfirm={() => void confirmDelete()}
            />
          )}
          {moveConflictFlow && activeMoveConflict && (
            <MoveConflictDialog
              key={objectKey(activeMoveConflict)}
              object={toObjectRef(activeMoveConflict)}
              busy={busy}
              message={moveConflictFlow.message}
              missingSource={moveConflictFlow.missingSource}
              replaceUnavailable={moveConflictFlow.replaceUnavailable}
              onClearMessage={clearMoveConflictMessage}
              onResolve={resolveMoveConflict}
              onCancel={cancelMoveConflicts}
            />
          )}

          </>)}

          {uploadConflict && <UploadConflictDialog {...uploadConflict} onChoose={resolveUploadConflict} />}

          <footer className="page-footer">
            <span>Cloud Storage · локальная версия</span>
            <span>API <i className="status-dot" /> подключён</span>
          </footer>
        </section>
      </main>
    </div>
  );
}

function FolderRow({
  folder,
  selected,
  onSelect,
  onOpen,
  onMove,
  onCopy,
  onDelete,
  onDownload,
  onDragStart,
  onDrop,
  onChanged,
  onMissing
}: {
  folder: FolderItem;
  selected: boolean;
  onSelect: (additive: boolean) => void;
  onOpen: () => void;
  onMove: () => void;
  onCopy: () => void;
  onDelete: () => void;
  onDownload: () => void;
  onDragStart: (event: DragEvent<HTMLDivElement>, item: DriveObject) => void;
  onDrop: (event: DragEvent<HTMLDivElement>, folder: FolderItem) => void;
  onChanged: () => void;
  onMissing: (reason: unknown) => void;
}) {
  const { onContextMenu, overlays } = useObjectActions(folder, { onChanged, onMissing, onMove, onCopy, onDelete, onDownload });
  return (
    <div
      className={`file-row folder-row${selected ? " is-selected" : ""}`}
      role="button"
      tabIndex={0}
      draggable
      onClick={(event: MouseEvent<HTMLDivElement>) => {
        if (event.ctrlKey || event.metaKey) {
          event.stopPropagation();
          onSelect(true);
        } else {
          onOpen();
        }
      }}
      onKeyDown={(event) => {
        if (event.key === "Enter" || event.key === " ") onOpen();
      }}
      onContextMenu={(event) => {
        if (!selected) onSelect(false);
        onContextMenu(event);
      }}
      onDragStart={(event) => onDragStart(event, folder)}
      onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => onDrop(event, folder)}
    >
      <span className="file-name-cell">
        <span className="file-icon folder-icon">▰</span>
        <span className="file-name">{folder.folderName}</span>
      </span>
      <span className="file-type">Папка</span>
      <span className="file-size">—</span>
      <span className="file-date">{formatDateTime(folder.updatedAt)}</span>
      {overlays}
    </div>
  );
}

function FileRow({
  file,
  selected,
  onSelect,
  onMove,
  onCopy,
  onDelete,
  onDownload,
  onPreview,
  onDragStart,
  onChanged,
  onMissing
}: {
  file: FileItem;
  selected: boolean;
  onSelect: (additive: boolean) => void;
  onMove: () => void;
  onCopy: () => void;
  onDelete: () => void;
  onDownload: () => void;
  onPreview: () => void;
  onDragStart: (event: DragEvent<HTMLDivElement>, item: DriveObject) => void;
  onChanged: () => void;
  onMissing: (reason: unknown) => void;
}) {
  const { onContextMenu, overlays } = useObjectActions(file, { onChanged, onMissing, onMove, onCopy, onDelete, onDownload, onPreview });
  const extension = file.fileExtension ? `.${file.fileExtension}` : "";
  const typeLabel = formatFileType(file.nameMimeType, file.fileExtension);
  const icon = file.mimeType.startsWith("image/") ? "▧" : file.mimeType.startsWith("video/") ? "▷" : "▤";
  return (
    <div
      className={`file-row${selected ? " is-selected" : ""}`}
      draggable
      onClick={(event: MouseEvent<HTMLDivElement>) => {
        const additive = event.ctrlKey || event.metaKey;
        onSelect(additive);
        if (!additive && (file.mimeType.startsWith("image/") || file.mimeType.startsWith("video/")
          || file.mimeType.startsWith("audio/") || ["application/pdf", "text/plain"].includes(file.mimeType))) {
          onPreview();
        }
      }}
      onContextMenu={(event) => {
        if (!selected) onSelect(false);
        onContextMenu(event);
      }}
      onDragStart={(event) => onDragStart(event, file)}
    >
      <span className="file-name-cell">
        <span className={`file-icon ${file.mimeType.startsWith("image/") ? "image-icon" : "document-icon"}`}>{icon}</span>
        <span className="file-name">{file.fileName}{extension}</span>
      </span>
      <span className="file-type" title={typeLabel}>{typeLabel}</span>
      <span className="file-size">{formatSize(file.fileSizeBytes)}</span>
      <span className="file-date">{formatDateTime(file.updatedAt)}</span>
      {overlays}
    </div>
  );
}

function objectKey(item: DriveObject): string {
  const { type, id } = toObjectRef(item);
  return `${type}:${id}`;
}

function uploadNameKey(name: string): string {
  return name.trim().toLowerCase();
}

function isObjectReference(value: unknown): value is { type: ObjectType; id: string } {
  if (!value || typeof value !== "object") return false;
  const reference = value as { type?: unknown; id?: unknown };
  return (reference.type === "FILE" || reference.type === "FOLDER")
    && typeof reference.id === "string";
}

function moveSummary({
  moved,
  unchanged,
  skipped
}: Pick<MoveConflictFlow, "moved" | "unchanged" | "skipped">): string {
  const outcomes = [
    moved ? `перемещено: ${moved}` : "",
    skipped ? `пропущено: ${skipped}` : "",
    unchanged ? `без изменений: ${unchanged}` : ""
  ].filter(Boolean);
  return outcomes.length
    ? `Перемещение завершено (${outcomes.join(", ")})`
    : "Изменений не потребовалось";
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

function copyErrorMessage(reason: unknown): string {
  if (reason instanceof ApiError) {
    if (reason.status === 507 || reason.code === "STORAGE_QUOTA_EXCEEDED") {
      return "Недостаточно места в хранилище";
    }
    if (reason.code === "CANNOT_MOVE_TO_SELF_OR_DESCENDANT") {
      return "Нельзя поместить папку в саму себя или в её подпапку";
    }
  }
  return messageFor(reason);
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

export default App;
