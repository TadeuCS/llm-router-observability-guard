import type { ReactNode } from 'react';

/** Rolagem horizontal focavel por teclado; em telas estreitas o CSS empilha cada linha (usa data-label das celulas). */
export const TableWrap = ({ label, children }: { label: string; children: ReactNode }) => (
  <div className="table-wrap stack" role="region" aria-label={label} tabIndex={0}>
    {children}
  </div>
);
