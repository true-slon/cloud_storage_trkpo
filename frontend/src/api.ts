import { uploadBody } from "./utils/uploadBody.ts";

export interface AuthTokens {
  accessToken: string;
  refreshToken: string;
  sessionId: string;
  tokenType: string;
  expiresIn: number;
}

export interface UserProfile {
  id: string;
  email: string;
  displayName: string;
  storageUsedBytes: number;
  storageLimitBytes: number;
  createdAt: string;
}

export interface StorageQuota {
  storageUsedBytes: number;
  storageLimitBytes: number;
  usagePercentage: number;
}

export interface FolderItem {
  id: string;
  folderName: string;
  fullPath: string;
  parentFolderId: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface FileItem {
  id: string;
  fileName: string;
  fileExtension: string;
  mimeType: string;
  fileSizeBytes: number;
  nameMimeType: string;
  category: string | null;
  previewStatus: string;
  parentFolderId: string | null;
  fullPath: string;
  createdAt: string;
  updatedAt: string;
}

export interface FolderListing {
  folders: FolderItem[];
  files: FileItem[];
  totalFolders: number;
  totalFiles: number;
}

export type ObjectType = "FILE" | "FOLDER";
export type FileCategory = "IMAGE" | "VIDEO" | "DOCUMENT" | "AUDIO";
export type MoveConflictResolution = "REPLACE" | "SKIP" | "RENAME";
export type MoveItemStatus = "MOVED" | "UNCHANGED" | "CONFLICT" | "SKIPPED";

export interface MoveObjectInput {
  type: ObjectType;
  id: string;
  resolution?: MoveConflictResolution;
  newName?: string;
}

export interface MoveItemResult {
  type: ObjectType;
  id: string;
  status: MoveItemStatus;
}

export interface MoveObjectsResponse {
  results: MoveItemResult[];
}

export interface CopyObjectInput {
  type: ObjectType;
  id: string;
}

export interface CopyItemResult {
  type: ObjectType;
  sourceId: string;
  id: string;
}

export interface CopyObjectsResponse {
  results: CopyItemResult[];
}

export interface ObjectProperties {
  type: ObjectType;
  id: string;
  name: string;
  extension: string | null;
  mimeType: string | null;
  category: FileCategory | null;
  sizeBytes: number;
  createdAt: string;
  updatedAt: string;
  fullPath: string;
}

export interface CheckNameResponse {
  normalizedName: string;
  valid: boolean;
  error: string | null;
  exists: boolean;
  existingObject: {
    type: ObjectType;
    id: string;
    name: string;
  } | null;
}

export interface GeneratedCopyName {
  name: string;
}

interface ApiProblem {
  detail?: string;
  code?: string;
}

const REFRESH_TOKEN_KEY = "cloud-storage.refresh-token";
const ACCESS_TOKEN_KEY = "cloud-storage.access-token";
let refreshInFlight: Promise<void> | null = null;

function hasSavedSession(): boolean {
  return Boolean(
    localStorage.getItem(ACCESS_TOKEN_KEY)
      && localStorage.getItem(REFRESH_TOKEN_KEY)
  );
}

export class ApiError extends Error {
  readonly status: number;
  readonly code?: string;

  constructor(message: string, status: number, code?: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

export async function resumeSession(): Promise<boolean> {
  if (!hasSavedSession()) return false;
  try {
    await refreshSession();
    return true;
  } catch {
    clearSession();
    return false;
  }

}

export async function login(email: string, password: string): Promise<void> {
  const tokens = await send<AuthTokens>("/app/v1/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password })
  });
  saveTokens(tokens);
}

export async function register(
  email: string,
  password: string,
  displayName: string
): Promise<void> {
  await send("/app/v1/auth/register", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      email,
      password,
      displayName: displayName.trim() || undefined
    })
  });
}

export async function logout(): Promise<void> {
  const refreshToken = localStorage.getItem(REFRESH_TOKEN_KEY);
  try {
    if (refreshToken) {
      await request("/app/v1/auth/logout", {
        method: "POST",
        headers: { "X-Refresh-Token": refreshToken }
      });
    }
  } finally {
    clearSession();
  }
}

export function clearSession(): void {
  localStorage.removeItem(ACCESS_TOKEN_KEY);
  localStorage.removeItem(REFRESH_TOKEN_KEY);
}

export async function getProfile(): Promise<UserProfile> {
  return request<UserProfile>("/app/v1/auth/me");
}

export async function getQuota(): Promise<StorageQuota> {
  return request<StorageQuota>("/api/user/storage");
}

export async function getFolderListing(
  parentFolderId: string | null,
  signal?: AbortSignal
): Promise<FolderListing> {
  const query = parentFolderId ? `?parentId=${encodeURIComponent(parentFolderId)}` : "";
  return request<FolderListing>(`/api/folders${query}`, { signal });
}

export async function createFolder(
  folderName: string,
  parentFolderId: string | null
): Promise<FolderItem> {
  return request<FolderItem>("/api/folders", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ folderName, parentFolderId })
  });
}

export async function checkQuota(totalSizeBytes: number): Promise<void> {
  await request("/api/user/storage/check", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ totalSizeBytes })
  });
}

export type UploadResolution =
  | { action: "CREATE" | "COPY" }
  | { action: "REPLACE"; replaceFileId: string };

export async function uploadFiles(
  files: File[],
  parentFolderId: string | null,
  resolutions?: UploadResolution[],
  onProgress?: (bytes: number[]) => void
): Promise<FileItem[]> {
  const query = parentFolderId ? `?parentFolderId=${encodeURIComponent(parentFolderId)}` : "";
  const { body, contentType, progress } = uploadBody(files, resolutions);
  function transfer() {
    return new Promise<Response>((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open("POST", `/api/files/batch${query}`);
      xhr.setRequestHeader("Content-Type", contentType);
      new Headers(withAccessToken({}).headers).forEach((value, key) => xhr.setRequestHeader(key, value));
      xhr.upload.onprogress = event => onProgress?.(progress(event.loaded));
      xhr.onerror = xhr.onabort = () => reject(new Error("Не удалось передать файлы"));
      xhr.onload = () => resolve(new Response(xhr.responseText, {
        status: xhr.status,
        headers: { "Content-Type": xhr.getResponseHeader("Content-Type") ?? "" }
      }));
      xhr.send(body);
    });
  }
  let response = await transfer();
  if (response.status === 401 && localStorage.getItem(REFRESH_TOKEN_KEY)) {
    await refreshSession();
    response = await transfer();
  }
  return readResponse<FileItem[]>(response);
}

export async function renameObject(
  type: ObjectType,
  id: string,
  name: string
): Promise<FileItem | FolderItem> {
  const path = type === "FOLDER" ? "/api/folders" : "/api/files";
  return request<FileItem | FolderItem>(`${path}/${encodeURIComponent(id)}`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ name })
  });
}

export async function checkObjectName({
  parentFolderId,
  name,
  type,
  excludeType,
  excludeId
}: {
  parentFolderId?: string | null;
  name: string;
  type?: ObjectType;
  excludeType?: ObjectType;
  excludeId?: string;
}): Promise<CheckNameResponse> {
  const params = new URLSearchParams({ name });
  if (parentFolderId) params.set("parentFolderId", parentFolderId);
  if (type) params.set("type", type);
  if (excludeType) params.set("excludeType", excludeType);
  if (excludeId) params.set("excludeId", excludeId);
  return request<CheckNameResponse>(`/api/objects/check-name?${params}`);
}

export async function generateCopyName({
  folderId,
  name,
  type
}: {
  folderId?: string | null;
  name: string;
  type: ObjectType;
}): Promise<GeneratedCopyName> {
  const params = new URLSearchParams({ name, type });
  if (folderId) params.set("folderId", folderId);
  return request<GeneratedCopyName>(`/api/objects/generate-copy-name?${params}`);
}

export async function copyObjects(
  objects: CopyObjectInput[],
  targetFolderId?: string | null
): Promise<CopyObjectsResponse> {
  const response = await request<unknown>("/api/objects/copy", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      objects,
      ...(targetFolderId == null ? {} : { targetFolderId })
    })
  });
  return parseCopyObjectsResponse(response, objects);
}

function parseCopyObjectsResponse(
  value: unknown,
  requestedObjects: CopyObjectInput[]
): CopyObjectsResponse {
  if (!isRecord(value) || !Array.isArray(value.results)) {
    throw new Error("Сервер вернул некорректный результат копирования");
  }

  const expected = new Set(requestedObjects.map((object) => `${object.type}:${object.id}`));
  if (expected.size !== requestedObjects.length || value.results.length !== requestedObjects.length) {
    throw new Error("Сервер вернул неполные результаты копирования");
  }

  const seen = new Set<string>();
  const results = value.results.map((candidate): CopyItemResult => {
    if (
      !isRecord(candidate)
      || !isObjectType(candidate.type)
      || typeof candidate.sourceId !== "string"
      || typeof candidate.id !== "string"
    ) {
      throw new Error("Сервер вернул некорректный результат копирования");
    }

    const key = `${candidate.type}:${candidate.sourceId}`;
    if (!expected.has(key) || seen.has(key)) {
      throw new Error("Сервер вернул некорректный результат копирования");
    }
    seen.add(key);
    return {
      type: candidate.type,
      sourceId: candidate.sourceId,
      id: candidate.id
    };
  });

  return { results };
}

export async function moveObjects(
  items: MoveObjectInput[],
  targetFolderId?: string | null
): Promise<MoveObjectsResponse> {
  const response = await request<unknown>("/api/objects/move", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      items,
      ...(targetFolderId == null ? {} : { targetFolderId })
    })
  });
  return parseMoveObjectsResponse(response, items);
}

function parseMoveObjectsResponse(
  value: unknown,
  requestedItems: MoveObjectInput[]
): MoveObjectsResponse {
  if (!isRecord(value) || !Array.isArray(value.results)) {
    throw new Error("Сервер вернул некорректный результат перемещения");
  }

  const expected = new Set(requestedItems.map((item) => `${item.type}:${item.id}`));
  if (expected.size !== requestedItems.length || value.results.length !== requestedItems.length) {
    throw new Error("Сервер вернул неполные результаты перемещения");
  }

  const seen = new Set<string>();
  const results = value.results.map((candidate): MoveItemResult => {
    if (
      !isRecord(candidate)
      || !isObjectType(candidate.type)
      || typeof candidate.id !== "string"
      || !isMoveItemStatus(candidate.status)
    ) {
      throw new Error("Сервер вернул некорректный результат перемещения");
    }

    const key = `${candidate.type}:${candidate.id}`;
    if (!expected.has(key) || seen.has(key)) {
      throw new Error("Сервер вернул некорректный результат перемещения");
    }
    seen.add(key);
    return {
      type: candidate.type,
      id: candidate.id,
      status: candidate.status
    };
  });

  return { results };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isObjectType(value: unknown): value is ObjectType {
  return value === "FILE" || value === "FOLDER";
}

function isMoveItemStatus(value: unknown): value is MoveItemStatus {
  return value === "MOVED"
    || value === "UNCHANGED"
    || value === "CONFLICT"
    || value === "SKIPPED";
}

export async function moveToTrash(objects: { type: ObjectType; id: string }[]): Promise<void> {
  const ids = (type: ObjectType) =>
    objects.filter((object) => object.type === type).map((object) => object.id);
  await request("/api/trash", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ fileIds: ids("FILE"), folderIds: ids("FOLDER") })
  });
}

export interface TrashItem {
  trashEntryId: string;
  objectType: ObjectType;
  objectId: string;
  name: string;
  originalPath: string;
  sizeBytes: number;
  deletedAt: string;
  daysUntilAutoDelete: number;
}

export interface TrashRestoreResult {
  objectId: string;
  objectType: ObjectType;
  name: string;
  restoredPath: string;
  restoredToRoot: boolean;
  notification: string | null;
}

export async function getTrash(): Promise<TrashItem[]> {
  return request<TrashItem[]>("/api/trash");
}

export async function restoreFromTrash(trashEntryId: string): Promise<TrashRestoreResult> {
  return request<TrashRestoreResult>(
    `/api/trash/${encodeURIComponent(trashEntryId)}/restore`,
    { method: "POST" }
  );
}

export async function deleteFromTrash(trashEntryId: string): Promise<void> {
  await request<void>(`/api/trash/${encodeURIComponent(trashEntryId)}`, { method: "DELETE" });
}

export async function emptyTrash(): Promise<void> {
  await request("/api/trash", { method: "DELETE" });
}

export async function getObjectProperties(
  type: ObjectType,
  id: string
): Promise<ObjectProperties> {
  const path = type === "FOLDER" ? "/api/folders" : "/api/files";
  return request<ObjectProperties>(
    `${path}/${encodeURIComponent(id)}/properties`
  );
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(path, withAccessToken(init));
  if (response.status === 401 && localStorage.getItem(REFRESH_TOKEN_KEY)) {
    try {
      await refreshSession();
      return send<T>(path, init, true);
    } catch {
      clearSession();
    }
  }
  return readResponse<T>(response);
}

export async function downloadObjects(
  objects: { type: ObjectType; id: string; name: string }[]
): Promise<void> {
  const single = objects.length === 1 && objects[0].type === "FILE" ? objects[0] : null;
  const ids = (type: ObjectType) =>
    objects.filter((object) => object.type === type).map((object) => object.id);
  const path = single ? `/api/files/${encodeURIComponent(single.id)}/download` : "/api/download";
  const init: RequestInit = single ? {} : {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ fileIds: ids("FILE"), folderIds: ids("FOLDER") })
  };

  let response = await fetch(path, withAccessToken(init));
  if (response.status === 401 && localStorage.getItem(REFRESH_TOKEN_KEY)) {
    try {
      await refreshSession();
      response = await fetch(path, withAccessToken(init));
    } catch {
      clearSession();
    }
  }
  if (!response.ok) await readResponse<never>(response);

  const url = URL.createObjectURL(await response.blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = single ? responseFileName(response) ?? single.name : "download.zip";
  document.body.append(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

function responseFileName(response: Response): string | undefined {
  const disposition = response.headers.get("Content-Disposition") ?? "";
  const value = /filename\*=UTF-8''([^;]+)/i.exec(disposition)?.[1];
  if (!value) return undefined;
  try {
    return decodeURIComponent(value);
  } catch {
    return undefined;
  }
}

export async function createShare(type: ObjectType, id: string, expiresAt: string | null) {
  return request<{ id: string; path: string }>(`/app/v1/share/${type.toLowerCase()}/${id}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ expiresAt })
  });
}

export async function revokeShare(id: string) {
  return request<void>(`/app/v1/share/${id}`, { method: "DELETE" });
}

export async function getFilePreview(fileId: string, signal?: AbortSignal): Promise<{ blob: Blob; name?: string }> {
  const path = `/api/files/${encodeURIComponent(fileId)}/preview`;
  let response = await fetch(path, withAccessToken({ signal }));
  if (response.status === 401 && localStorage.getItem(REFRESH_TOKEN_KEY)) {
    try {
      await refreshSession();
    } catch (reason) {
      clearSession();
      throw reason;
    }
    response = await fetch(path, withAccessToken({ signal }));
  }
  if (!response.ok) await readResponse<never>(response);
  return { blob: await response.blob(), name: responseFileName(response) };
}

const PREVIEW_POLL_INTERVAL_MS = 3000;
const PREVIEW_MAX_RECHECKS = 10;

export async function waitForFilePreview(fileId: string, signal: AbortSignal, onPending: () => void) {
  for (let attempt = 0; ; attempt++) {
    signal.throwIfAborted();
    try {
      return await getFilePreview(fileId, signal);
    } catch (reason) {
      if (!(reason instanceof ApiError) || reason.code !== "PREVIEW_NOT_READY"
          || attempt >= PREVIEW_MAX_RECHECKS) {
        throw reason;
      }
    }

    signal.throwIfAborted();
    onPending();
    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => {
        signal.removeEventListener("abort", cancel);
        resolve();
      }, PREVIEW_POLL_INTERVAL_MS);
      function cancel() {
        clearTimeout(timer);
        reject(signal.reason);
      }
      signal.addEventListener("abort", cancel, { once: true });
    });
  }
}

async function send<T>(
  path: string,
  init: RequestInit,
  authenticated = false
): Promise<T> {
  const response = await fetch(path, authenticated ? withAccessToken(init) : init);
  return readResponse<T>(response);
}

function withAccessToken(init: RequestInit): RequestInit {
  const headers = new Headers(init.headers);
  const accessToken = localStorage.getItem(ACCESS_TOKEN_KEY);
  if (accessToken) headers.set("Authorization", `Bearer ${accessToken}`);
  return { ...init, headers };
}

function refreshSession(): Promise<void> {
  if (refreshInFlight) return refreshInFlight;
  const refreshToken = localStorage.getItem(REFRESH_TOKEN_KEY);
  if (!refreshToken) throw new ApiError("Сессия завершена. Войдите снова.", 401);
  refreshInFlight = send<AuthTokens>("/app/v1/auth/refresh", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ refreshToken })
  })
    .then(saveTokens)
    .finally(() => {
      refreshInFlight = null;
    });
  return refreshInFlight;
}

function saveTokens(tokens: AuthTokens): void {
  localStorage.setItem(ACCESS_TOKEN_KEY, tokens.accessToken);
  localStorage.setItem(REFRESH_TOKEN_KEY, tokens.refreshToken);
}

async function readResponse<T>(response: Response): Promise<T> {
  if (response.status === 204) return undefined as T;
  const contentType = response.headers.get("content-type") ?? "";
  const body: unknown = contentType.includes("json")
    ? await response.json()
    : await response.text();
  if (!response.ok) {
    const problem = body as ApiProblem;
    throw new ApiError(
      problem.detail || "Не удалось выполнить запрос",
      response.status,
      problem.code
    );
  }
  return body as T;
}

export interface SearchResult {
  id: string;
  type: ObjectType;
  category: FileCategory | null;
  name: string;
  fullPath: string;
  parentFolderId: string | null;
  mimeType: string | null;
  fileSizeBytes: number | null;
  updatedAt: string;
}

export interface SearchParameters {
  query: string;
  category: FileCategory | null;
  folderId: string | null;
}

export function searchObjects(
  { query, category, folderId }: SearchParameters,
  signal: AbortSignal
): Promise<SearchResult[]> {
  const params = new URLSearchParams({ q: query });
  if (category) params.set("category", category);
  if (folderId) params.set("folderId", folderId);
  return request<SearchResult[]>(`/api/search?${params}`, { signal });
}
