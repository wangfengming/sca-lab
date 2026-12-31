import type { ReactNode } from 'react';

export type IconName =
  | 'overview'
  | 'config'
  | 'discovery'
  | 'sentinel'
  | 'cache'
  | 'lock'
  | 'delay'
  | 'stream'
  | 'outbox'
  | 'mq'
  | 'index'
  | 'refresh'
  | 'play'
  | 'trash'
  | 'plus'
  | 'bolt';

const paths: Record<IconName, ReactNode> = {
  overview: (
    <>
      <rect x="3" y="3" width="7" height="7" rx="1.5" />
      <rect x="14" y="3" width="7" height="7" rx="1.5" />
      <rect x="3" y="14" width="7" height="7" rx="1.5" />
      <rect x="14" y="14" width="7" height="7" rx="1.5" />
    </>
  ),
  config: (
    <>
      <path d="M4 6h10M18 6h2M4 12h2M10 12h10M4 18h8M16 18h4" />
      <circle cx="16" cy="6" r="2" />
      <circle cx="8" cy="12" r="2" />
      <circle cx="14" cy="18" r="2" />
    </>
  ),
  discovery: (
    <>
      <circle cx="12" cy="5" r="2.5" />
      <circle cx="5" cy="18" r="2.5" />
      <circle cx="19" cy="18" r="2.5" />
      <path d="M12 7.5v4M12 11.5l-5.5 4.5M12 11.5l5.5 4.5" />
    </>
  ),
  sentinel: (
    <>
      <path d="M12 3l7 3v6c0 4.2-2.8 7.2-7 9-4.2-1.8-7-4.8-7-9V6l7-3z" />
      <path d="M9 12l2 2 4-4" />
    </>
  ),
  cache: (
    <>
      <ellipse cx="12" cy="6" rx="7" ry="3" />
      <path d="M5 6v6c0 1.7 3.1 3 7 3s7-1.3 7-3V6" />
      <path d="M5 12v6c0 1.7 3.1 3 7 3s7-1.3 7-3v-6" />
    </>
  ),
  lock: (
    <>
      <rect x="5" y="11" width="14" height="9" rx="2" />
      <path d="M8 11V8a4 4 0 018 0v3" />
      <path d="M12 15v2" />
    </>
  ),
  delay: (
    <>
      <circle cx="12" cy="12" r="8.5" />
      <path d="M12 7v5l3.5 2" />
    </>
  ),
  stream: (
    <>
      <path d="M3 7h6l3 5h9M3 17h6l3-5" />
      <circle cx="18" cy="7" r="0.8" fill="currentColor" />
    </>
  ),
  outbox: (
    <>
      <path d="M4 13v5a1 1 0 001 1h14a1 1 0 001-1v-5" />
      <path d="M12 4v9M8.5 9.5L12 13l3.5-3.5" />
    </>
  ),
  mq: (
    <>
      <path d="M4 6h16v12H4z" />
      <path d="M4 7l8 6 8-6" />
    </>
  ),
  index: (
    <>
      <path d="M5 4h14v16H5z" />
      <path d="M5 9h14M5 14h14M10 4v16" />
    </>
  ),
  refresh: (
    <>
      <path d="M20 11a8 8 0 10-2.3 6.7" />
      <path d="M20 5v6h-6" />
    </>
  ),
  play: <path d="M8 5.5v13l10-6.5-10-6.5z" />,
  trash: (
    <>
      <path d="M4 7h16M9 7V5h6v2M6.5 7l1 12h9l1-12" />
      <path d="M10 11v5M14 11v5" />
    </>
  ),
  plus: <path d="M12 5v14M5 12h14" />,
  bolt: <path d="M13 3L5 13h5l-1 8 8-10h-5l1-8z" />,
};

interface IconProps {
  name: IconName;
  size?: number;
  className?: string;
}

export function Icon({ name, size = 16, className }: IconProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.7"
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      aria-hidden="true"
    >
      {paths[name]}
    </svg>
  );
}
