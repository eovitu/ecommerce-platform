import type { ReactNode } from 'react';
import { Link } from 'react-router';

export function Arrow({ back, className = 'size-5' }: { back?: boolean; className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className={`${className} ${back ? 'rotate-180' : ''}`}>
      <path d="M4 12h16M13 5l7 7-7 7" />
    </svg>
  );
}

export function ArrowLink({ to, children }: { to: string; children: ReactNode }) {
  return (
    <Link to={to} className="com-seta w-fit rounded-full">
      <span className="tecla">{children}</span>
      <span className="capsula"><Arrow /></span>
    </Link>
  );
}
