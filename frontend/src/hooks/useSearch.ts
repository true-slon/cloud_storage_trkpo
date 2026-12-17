import { useEffect, useRef, useState } from "react";
import { ApiError, searchObjects, type SearchResult } from "../api";

export const SEARCH_DEBOUNCE_MS = 200;

export type SearchStatus = "idle" | "loading" | "ready" | "error";

export interface SearchState {
  status: SearchStatus;
  results: SearchResult[];
  query: string;
  error: unknown;
}

const IDLE: SearchState = { status: "idle", results: [], query: "", error: null };

interface UseSearchOptions {
  onUnauthorized?: () => void;
}

export default function useSearch(text: string, { onUnauthorized }: UseSearchOptions = {}) {
  const query = text.trim();
  const [state, setState] = useState<SearchState>(IDLE);
  const unauthorizedRef = useRef(onUnauthorized);
  unauthorizedRef.current = onUnauthorized;

  useEffect(() => {
    if (!query) {
      setState((current) => (current.status === "idle" ? current : IDLE));
      return;
    }

    const controller = new AbortController();
    setState((current) => ({ ...current, status: "loading" }));

    const timer = window.setTimeout(() => {
      searchObjects(query, controller.signal)
        .then((results) => {
          if (controller.signal.aborted) return;
          setState({ status: "ready", results, query, error: null });
        })
        .catch((reason: unknown) => {
          if (controller.signal.aborted) return;
          if (reason instanceof ApiError && reason.status === 401) {
            unauthorizedRef.current?.();
          }
          setState({ status: "error", results: [], query, error: reason });
        });
    }, SEARCH_DEBOUNCE_MS);

    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [query]);

  return state;
}