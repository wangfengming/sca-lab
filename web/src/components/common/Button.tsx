import classNames from 'classnames';
import type { ButtonHTMLAttributes } from 'react';
import ui from './ui.module.css';

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'ghost' | 'danger';
  size?: 'sm' | 'md';
}

export function Button({ variant = 'secondary', size = 'md', className, type, ...rest }: ButtonProps) {
  return (
    <button
      type={type ?? 'button'}
      className={classNames(ui.button, variant !== 'secondary' && ui[variant], size === 'sm' && ui.sm, className)}
      {...rest}
    />
  );
}
