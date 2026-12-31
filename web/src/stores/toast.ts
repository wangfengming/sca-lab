import { createEmitter } from '../utils/emitter';

export type ToastTone = 'ok' | 'error' | 'info';

export interface ToastItem {
  id: number;
  tone: ToastTone;
  text: string;
}

let items: ToastItem[] = [];
let nextId = 1;
const changes = createEmitter();
const timers = new Map<number, ReturnType<typeof setTimeout>>();

function push(text: string, tone: ToastTone): void {
  const id = nextId++;
  const item: ToastItem = { id, tone, text };
  items = [...items, item];
  changes.emit();
  const timer = setTimeout(() => removeToast(id), tone === 'error' ? 5000 : 3000);
  timers.set(id, timer);
}

export function removeToast(id: number): void {
  const timer = timers.get(id);
  if (timer) {
    clearTimeout(timer);
    timers.delete(id);
  }
  items = items.filter((t) => t.id !== id);
  changes.emit();
}

export function subscribeToasts(listener: () => void): () => void {
  return changes.subscribe(listener);
}

export function getToastsSnapshot(): ToastItem[] {
  return items;
}

export const toast = {
  success(text: string) {
    push(text, 'ok');
  },
  error(text: string) {
    push(text, 'error');
  },
  info(text: string) {
    push(text, 'info');
  },
};
