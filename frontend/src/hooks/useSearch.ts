import { useEffect, useMemo, useRef, useState } from "react";
import { ApiError, searchObjects, type SearchParameters, type SearchResult } from "../api";

export type SearchStatus = "idle" | "loading" | "ready" | "error";

export interface SearchState {
  status: SearchStatus;
  results: SearchResult[];
  error: unknown;
}

const IDLE: SearchState = { status: "idle", results: [], error: null };
const LOADING: SearchState = { ...IDLE, status: "loading" };

interface UseSearchOptions extends SearchParameters {
  revision: number;
  onUnauthorized?: () => void;
}

export default function useSearch({
  query: text,
  category,
  folderId,
  revision,
  onUnauthorized
}: UseSearchOptions): SearchState {
  const query = text.trim();
  const request = useMemo(() => ({ query, category, folderId, revision }), [query, category, folderId, revision]);
  const [settled, setSettled] = useState<{ request: SearchParameters; state: SearchState }>();
  const unauthorizedRef = useRef(onUnauthorized);
  unauthorizedRef.current = onUnauthorized;

  useEffect(() => {
    if (!request.query) return;
    // No stored name exceeds 255 code points. Avoid oversized request URLs.
    if (Array.from(request.query).length > 255) {
      setSettled({ request, state: { status: "ready", results: [], error: null } });
      return;
    }

    const controller = new AbortController();

    searchObjects(request, controller.signal)
      .then((results) => {
        if (controller.signal.aborted) return;
        setSettled({ request, state: { status: "ready", results, error: null } });
      })
      .catch((reason: unknown) => {
        if (controller.signal.aborted) return;
        if (reason instanceof ApiError && reason.status === 401) {
          unauthorizedRef.current?.();
        }
        setSettled({ request, state: { status: "error", results: [], error: reason } });
      });

    return () => {
      controller.abort();
    };
  }, [request]);

  if (!query) return IDLE;
  return settled?.request === request ? settled.state : LOADING;
}
