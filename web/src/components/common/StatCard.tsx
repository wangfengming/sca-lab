import classNames from 'classnames';
import type { ReactNode } from 'react';
import ui from './ui.module.css';

interface StatCardProps {
  label: string;
  value: ReactNode;
  hint?: ReactNode;
  tone?: 'default' | 'accent' | 'danger';
}

export function StatCard({ label, value, hint, tone = 'default' }: StatCardProps) {
  return (
    <div className={classNames(ui.stat, tone === 'accent' && ui.statAccent, tone === 'danger' && ui.statDanger)}>
      <div className={ui.statLabel}>{label}</div>
      <div className={ui.statValue}>{value}</div>
      {hint && <div className={ui.statHint}>{hint}</div>}
    </div>
  );
}
