import classNames from 'classnames';
import type { ReactNode } from 'react';
import ui from './ui.module.css';

interface CardProps {
  title?: string;
  subtitle?: string;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
}

export function Card({ title, subtitle, actions, children, className }: CardProps) {
  return (
    <section className={classNames(ui.card, className)}>
      {(title || actions) && (
        <div className={ui.cardHead}>
          <div>
            {title && <h3 className={ui.cardTitle}>{title}</h3>}
            {subtitle && <p className={ui.cardSub}>{subtitle}</p>}
          </div>
          {actions && <div className={ui.row}>{actions}</div>}
        </div>
      )}
      {children}
    </section>
  );
}
