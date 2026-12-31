export interface Emitter<T = void> {
  emit(payload: T): void;
  subscribe(listener: (payload: T) => void): () => void;
  readonly size: number;
}

/** 全项目唯一的发布订阅件：store 的变更通知都用它。 */
export function createEmitter<T = void>(): Emitter<T> {
  const listeners = new Set<(payload: T) => void>();
  return {
    emit(payload: T) {
      for (const listener of listeners) listener(payload);
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    get size() {
      return listeners.size;
    },
  };
}
