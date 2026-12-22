// XHR reports bytes for the whole multipart request. Track exact file offsets
// so metadata and boundaries never count as file progress.
export function uploadBody(files: File[], resolutions?: unknown[]) {
  const random = crypto.getRandomValues(new Uint32Array(4));
  const boundary = "----cloudstorage" + random.join("-");
  const parts: BlobPart[] = [];
  let offset = 0;
  function append(part: Blob) {
    parts.push(part);
    offset += part.size;
  }
  const spans = files.map(file => {
    // filename* excludes these characters even though encodeURIComponent leaves them intact.
    const name = encodeURIComponent(file.name).replace(/['()*]/g, character =>
      "%" + character.charCodeAt(0).toString(16).toUpperCase()
    );
    const mime = file.type.replace(/[\r\n]/g, "") || "application/octet-stream";
    append(new Blob([
      `--${boundary}\r\n`,
      `Content-Disposition: form-data; name="files"; filename="file"; filename*=UTF-8''${name}\r\n`,
      `Content-Type: ${mime}\r\n\r\n`
    ]));
    const start = offset;
    append(file);
    append(new Blob(["\r\n"]));
    return { start, size: file.size };
  });
  if (resolutions) {
    append(new Blob([
      `--${boundary}\r\n`,
      'Content-Disposition: form-data; name="resolutions"; filename="resolutions.json"\r\n',
      "Content-Type: application/json\r\n\r\n",
      JSON.stringify(resolutions), "\r\n"
    ]));
  }
  append(new Blob([`--${boundary}--\r\n`]));
  return {
    body: new Blob(parts, { type: "multipart/form-data; boundary=" + boundary }),
    contentType: "multipart/form-data; boundary=" + boundary,
    progress: (loaded: number) => spans.map(({ start, size }) =>
      Math.max(0, Math.min(size, loaded - start)))
  };
}
