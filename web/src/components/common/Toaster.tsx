import classNames from 'classnames';
import { useSyncExternalStore } from 'react';
import { getToastsSnapshot, removeToast, subscribeToasts } from '../../stores/toast';
import styles from './Toaster.module.css';

export function Toaster() {
  const toasts = useSyncExternalStore(subscribeToasts, getToastsSnapshot);

  if (toasts.length === 0) return null;

  return (
    <div className={styles.stack} aria-live="polite">
      {toasts.map((item) => (
        <button
          key={item.id}
          type="button"
          className={classNames(styles.toast, item.tone === 'error' && styles.error, item.tone === 'ok' && styles.ok)}
          onClick={() => removeToast(item.id)}
        >
          {item.text}
        </button>
      ))}
    </div>
  );
}
