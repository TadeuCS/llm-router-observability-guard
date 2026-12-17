import { render, screen, within } from '@testing-library/react';
import { BreakersView } from './BreakersView';
import { fakeClient } from '../test/fakeClient';
import { breakers } from '../test/fixtures';

describe('Circuit breakers', () => {
  it('mostra um cartao por tier com nome, estado e failure rate', async () => {
    render(<BreakersView client={fakeClient()} pollMs={0} />);
    const card = await screen.findByRole('article', { name: /tier2/i });
    expect(within(card).getByText('OPEN')).toBeInTheDocument();
    expect(within(card).getByText('62,5%')).toBeInTheDocument();
    expect(within(card).getByText('31')).toBeInTheDocument();
  });

  it('destaca breaker aberto com aviso em texto e classe, nao so cor', async () => {
    render(<BreakersView client={fakeClient()} pollMs={0} />);
    const open = await screen.findByRole('article', { name: /tier2/i });
    expect(open).toHaveClass('breaker-alert');
    expect(within(open).getByText(/tráfego desviado/i)).toBeInTheDocument();
    expect(screen.getByRole('article', { name: /tier0/i })).not.toHaveClass('breaker-alert');
  });

  it('trata FORCED_OPEN como alerta e mostra n/d quando nao ha amostras', async () => {
    const b = { breakers: [{ ...breakers.breakers[2]!, state: 'FORCED_OPEN' as const }] };
    render(<BreakersView client={fakeClient({ getBreakers: async () => b })} pollMs={0} />);
    const card = await screen.findByRole('article', { name: /tier3/i });
    expect(card).toHaveClass('breaker-alert');
    expect(within(card).getAllByText('n/d').length).toBeGreaterThan(0);
  });

  it('resume quantos breakers estao abertos em regiao aria-live', async () => {
    render(<BreakersView client={fakeClient()} pollMs={0} />);
    expect(await screen.findByText('1 de 3 breakers abertos')).toBeInTheDocument();
  });

  it('mostra vazio e erro', async () => {
    const { unmount } = render(<BreakersView client={fakeClient({ getBreakers: async () => ({ breakers: [] }) })} pollMs={0} />);
    expect(await screen.findByText(/nenhum circuit breaker/i)).toBeInTheDocument();
    unmount();
    render(<BreakersView client={fakeClient({ getBreakers: async () => Promise.reject(new Error('x')) })} pollMs={0} />);
    expect(await screen.findByRole('alert')).toBeInTheDocument();
  });
});
