import test from "node:test";
import assert from "node:assert/strict";
import { setImmediate as flush } from "node:timers/promises";
import { ApiError, waitForFilePreview } from "./src/api.ts";
import { validatePassword } from "./src/utils/authValidation.ts";
import { validateName, validateRename, withInheritedExtension } from "./src/utils/nameValidator.ts";
import { advanceMoveConflict } from "./src/utils/moveConflicts.ts";
import { uploadBody } from "./src/utils/uploadBody.ts";
import { formatFileType } from "./src/utils/format.ts";
import { toObjectRef } from "./src/utils/objectModel.ts";

test("type labels in folder and search rows never expose a raw MIME type", () => {
  assert.equal(formatFileType("image/jpeg", "jpg"), "Изображение (JPG)");
  assert.equal(formatFileType("video/mp4", "mp4"), "Видео (MP4)");
  assert.equal(formatFileType("audio/mpeg", "mp3"), "Аудио (MP3)");
  assert.equal(formatFileType("application/pdf", "pdf"), "Документ (PDF)");
  assert.equal(formatFileType("text/plain; charset=UTF-8"), "Документ");
  assert.equal(formatFileType("application/zip", "zip"), "Архив (ZIP)");
  assert.equal(formatFileType("application/octet-stream", "xyz"), "Файл (XYZ)");
  assert.equal(formatFileType(null), "Файл");
});

test("password length counts Unicode code points without an implicit maximum", () => {
  assert.ok(validatePassword("🙂".repeat(7)));
  assert.equal(validatePassword("🙂".repeat(8)), null);
  assert.equal(validatePassword("я".repeat(270_000)), null);
});

test("folder names and inherited extensions use the same 255 character limit", () => {
  assert.equal(validateName("    "), "NAME_EMPTY");
  assert.equal(validateName("𐐀".repeat(255)), null);
  assert.equal(validateName("a".repeat(256)), "NAME_TOO_LONG");
  assert.equal(validateName("a" + " ".repeat(270_000) + "b"), "NAME_TOO_LONG");
  const finalName = withInheritedExtension("а".repeat(252), "txt");
  assert.equal(validateName(finalName, { isFile: true }), "NAME_TOO_LONG");
  assert.equal(toObjectRef({ fileName: "copy.txt", fileExtension: "txt" }).name, "copy.txt.txt");
});

test("unchanged copy names are recognized after inheriting the extension (F_Fs_5, F_Fs_36)", () => {
  const file = toObjectRef({ fileName: "отчёт (1)", fileExtension: "txt" });
  for (const input of ["отчёт (1).txt", "отчёт (1)", "  отчёт (1)  "]) {
    const result = validateRename(input, file);
    assert.equal(result.unchanged, true);
    assert.equal(result.validationCode, null);
  }
  assert.equal(validateRename("отчёт (2)", file).validationCode, "NAME_INVALID_CHARACTER");
  assert.equal(validateRename(" ", file).validationCode, "NAME_EMPTY");
  assert.equal(validateRename("новый", file).finalName, "новый.txt");
  assert.equal(validateRename("новый.pdf", file).finalName, "новый.pdf");
});

function moveFlow() {
  return {
    targetFolderId: "target",
    conflicts: [
      { id: "a", fileName: "A", fileExtension: "txt" },
      { id: "b", folderName: "B" },
      { id: "c", folderName: "C" }
    ],
    moved: 1, skipped: 0, unchanged: 0,
    replaceUnavailable: true, message: "Ошибка предыдущего объекта"
  };
}

test("a missing source advances only its own move conflict (F_Fs_34, F_Adj_2)", () => {
  const missing = new ApiError("Объект не найден. Возможно, он был удалён", 404, "OBJECT_NOT_FOUND");
  const next = advanceMoveConflict(moveFlow(), missing);
  assert.deepEqual(next.conflicts.map(item => item.id), ["b", "c"]);
  assert.deepEqual(next.missingSource, { name: "A.txt", message: missing.message });
  assert.equal(next.moved, 1);
  assert.equal(next.skipped, 0);
  assert.equal(next.replaceUnavailable, false);
  assert.equal(next.message, "");
  const last = advanceMoveConflict(next, "SKIPPED");
  assert.equal(last.missingSource, undefined);
  assert.equal(last.skipped, 1);
  assert.equal(last.conflicts[0].id, "c");
  assert.deepEqual(advanceMoveConflict(last, missing).conflicts, []);
});

test("a missing destination ends the whole move queue (F_Adj_5)", () => {
  const missing = new ApiError("Папка назначения не найдена", 404, "TARGET_FOLDER_NOT_FOUND");
  const next = advanceMoveConflict(moveFlow(), missing);
  assert.deepEqual(next.conflicts, []);
  assert.equal(next.missingSource, undefined);
  assert.equal(next.moved, 1);
});

test("multipart filename* round-trips copy names across a mixed batch (F_Upl_1, 3, 6)", async () => {
  const files = ["первый.txt", "отчёт (1).txt", "O'Brien (2)*+%25.txt"].map(
    name => new File(["data"], name)
  );
  const { body } = uploadBody(files, [
    { action: "CREATE" }, { action: "REPLACE", replaceFileId: "file-id" }, { action: "CREATE" }
  ]);
  const names = Array.from((await body.text()).matchAll(/filename\*=UTF-8''([^\r\n]+)/g), match => match[1]);
  assert.deepEqual(names.map(decodeURIComponent), files.map(file => file.name));
  assert.ok(names.every(name => !/['()* ]/.test(name)));
  assert.ok(names[1].endsWith("%20%281%29.txt"));
});

test("multipart progress excludes headers, separators and conflict decisions", async () => {
  const files = [new File(["12345"], "отчёт 1.txt"), new File(["файл"], "текст.txt"), new File([], "empty")];
  const { body, progress } = uploadBody(files, [{ action: "COPY" }, { action: "CREATE" }, { action: "CREATE" }]);
  const data = Buffer.from(await body.arrayBuffer());
  assert.ok(data.includes(encodeURIComponent(files[0].name)));
  assert.deepEqual(progress(0), [0, 0, 0]);
  assert.deepEqual(progress(data.indexOf("12345") + 3), [3, 0, 0]);
  assert.deepEqual(progress(data.indexOf("файл") + 4), [5, 4, 0]);
  assert.deepEqual(progress(data.length), [5, 8, 0]);
});

function previewRequests(t, responses) {
  const saved = Object.getOwnPropertyDescriptor(globalThis, "localStorage");
  Object.defineProperty(globalThis, "localStorage", {
    configurable: true, value: { getItem: () => null }
  });
  t.after(() => {
    if (saved) Object.defineProperty(globalThis, "localStorage", saved);
    else delete globalThis.localStorage;
  });
  t.mock.timers.enable({ apis: ["setTimeout"] });
  return t.mock.method(globalThis, "fetch", async (path, { signal }) => {
    assert.equal(path, "/api/files/abc/preview");
    signal.throwIfAborted();
    const [status, code] = responses.shift();
    if (status === 200) return new Response("image", { headers: { "Content-Type": "image/webp" } });
    return Response.json({ status, code, detail: code }, { status });
  });
}

test("pending preview opens when ready without reopening the dialog", async t => {
  const requests = previewRequests(t, [[409, "PREVIEW_NOT_READY"], [200]]);
  const pending = t.mock.fn();
  const result = waitForFilePreview("abc", new AbortController().signal, pending);
  await flush();
  assert.equal(pending.mock.callCount(), 1);
  t.mock.timers.tick(2999);
  assert.equal(requests.mock.callCount(), 1);
  t.mock.timers.tick(1);
  assert.equal((await result).blob.type, "image/webp");
  assert.equal(requests.mock.callCount(), 2);
});

test("generation failure stops preview polling immediately", async t => {
  const requests = previewRequests(t, [[409, "PREVIEW_NOT_READY"], [422, "PREVIEW_GENERATION_FAILED"]]);
  const result = waitForFilePreview("abc", new AbortController().signal, () => {});
  await flush();
  t.mock.timers.tick(3000);
  await assert.rejects(result, { status: 422, code: "PREVIEW_GENERATION_FAILED" });
  t.mock.timers.tick(30000);
  assert.equal(requests.mock.callCount(), 2);
});

test("preview polling has a limit and can be restarted manually", async t => {
  const requests = previewRequests(t, [...Array(11).fill([409, "PREVIEW_NOT_READY"]), [200]]);
  const check = () => waitForFilePreview("abc", new AbortController().signal, () => {});
  const delayed = assert.rejects(check(), { code: "PREVIEW_NOT_READY" });
  for (let i = 0; i < 10; i++) {
    await flush();
    t.mock.timers.tick(3000);
  }
  await delayed;
  assert.equal(requests.mock.callCount(), 11);
  assert.equal((await check()).blob.type, "image/webp");
});

test("closing the preview cancels the scheduled check", async t => {
  const requests = previewRequests(t, [[409, "PREVIEW_NOT_READY"]]);
  const controller = new AbortController();
  const result = waitForFilePreview("abc", controller.signal, () => {});
  await flush();
  controller.abort();
  await assert.rejects(result, { name: "AbortError" });
  t.mock.timers.tick(30000);
  assert.equal(requests.mock.callCount(), 1);
});

test("preview errors other than pending do not trigger retries", async t => {
  const errors = [[422, "PREVIEW_GENERATION_FAILED"], [404, "FILE_NOT_FOUND"], [503, "STORAGE_UNAVAILABLE"]];
  const requests = previewRequests(t, [...errors]);
  for (const [status, code] of errors) {
    await assert.rejects(waitForFilePreview("abc", new AbortController().signal, assert.fail),
      e => e instanceof ApiError && e.status === status && e.code === code);
  }
  assert.equal(requests.mock.callCount(), errors.length);
});
