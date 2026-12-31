import classNames from 'classnames';
import type { ReactNode } from 'react';
import ui from './ui.module.css';

interface TagProps {
  tone?: 'neutral' | 'ok' | 'warn' | 'danger' | 'accent';
  dot?: boolean;
  children: ReactNode;
}

export function Tag({ tone = 'neutral', dot = false, children }: TagProps) {
  return (
    <span className={classNames(ui.tag, tone !== 'neutral' && ui['tag' + tone[0].toUpperCase() + tone.slice(1)])}>
      {dot && <span className={ui.dot} />}
      {children}
    </span>
  );
}
