import { render, screen, within } from '@testing-library/react';
import { Overview } from './Overview';
import { fakeClient } from '../test/fakeClient';
import { summary } from '../test/fixtures';

describe('Visao geral', () => {
  it('mostra os cinco KPIs com os valores formatados', async () => {
    render(<Overview client={fakeClient()} pollMs={0} />);
    expect(await screen.findByText('1.284')).toBeInTheDocument();
    expect(screen.getByText(/93 com fallback/)).toBeInTheDocument();
    expect(screen.getByText('US$ 61,80')).toBeInTheDocument();
    expect(screen.getByText('17')).toBeInTheDocument();
    expect(screen.getByText('1,84 s')).toBeInTheDocument();
  });

  it('explica que o p95 considera a janela de 24h', async () => {
    render(<Overview client={fakeClient()} pollMs={0} />);
    expect(await screen.findByText(/janela de 24h/i)).toBeInTheDocument();
  });

  it('mostra custo diario contra o threshold em uma barra de progresso acessivel', async () => {
    render(<Overview client={fakeClient()} pollMs={0} />);
    const bar = await screen.findByRole('progressbar', { name: /custo diário/i });
    expect(bar).toHaveAttribute('aria-valuenow', '14');
    expect(bar).toHaveAttribute('aria-valuemax', '100');
    expect(screen.getByText(/de US\$ 5,00/)).toBeInTheDocument();
  });

  it('destaca o p95 acima do SLA e o custo acima do threshold', async () => {
    const s = { ...summary, p95LatencyMs: 3400, dailyCostUsd: 6 };
    render(<Overview client={fakeClient({ getSummary: async () => s })} pollMs={0} />);
    expect(await screen.findByText('Acima do SLA')).toBeInTheDocument();
    expect(screen.getByText('Acima do limite')).toBeInTheDocument();
    expect(screen.getByRole('progressbar', { name: /custo diário/i })).toHaveAttribute('aria-valuenow', '100');
  });

  it('lista requisicoes por tier e estado do breaker', async () => {
    render(<Overview client={fakeClient()} pollMs={0} />);
    const table = await screen.findByRole('table', { name: /requisições por tier/i });
    const row = within(table).getByRole('row', { name: /TIER_2_CODE_FREE/ });
    expect(within(row).getByText('264')).toBeInTheDocument();
    expect(within(row).getByText('OPEN')).toBeInTheDocument();
  });

  it('mostra vazio quando nao ha requisicoes', async () => {
    const s = { ...summary, totalRequests: 0, requestsByTier: {}, circuitBreakerStates: {} };
    render(<Overview client={fakeClient({ getSummary: async () => s })} pollMs={0} />);
    expect(await screen.findByText(/nenhuma requisição registrada/i)).toBeInTheDocument();
  });

  it('mostra erro com botao de tentar novamente', async () => {
    render(<Overview client={fakeClient({ getSummary: async () => Promise.reject(new Error('API fora')) })} pollMs={0} />);
    expect(await screen.findByRole('alert')).toHaveTextContent('API fora');
    expect(screen.getByRole('button', { name: /tentar novamente/i })).toBeInTheDocument();
  });

  it('mostra carregando antes da resposta', () => {
    render(<Overview client={fakeClient({ getSummary: () => new Promise(() => {}) })} pollMs={0} />);
    expect(screen.getByRole('status')).toHaveTextContent(/carregando/i);
  });

  it('evita divisao por zero quando o threshold e 0', async () => {
    const s = { ...summary, dailyCostThresholdUsd: 0, p95LatencySlaMs: 0 };
    render(<Overview client={fakeClient({ getSummary: async () => s })} pollMs={0} />);
    expect(await screen.findByRole('progressbar', { name: /custo diário/i })).toHaveAttribute('aria-valuenow', '0');
  });
});

describe('Visao geral: atualizacao com falha', () => {
  it('mantem os dados e avisa quando uma atualizacao falha', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let n = 0;
    const getSummary = async () => {
      if (n++ > 0) throw new Error('queda');
      return summary;
    };
    render(<Overview client={fakeClient({ getSummary })} pollMs={1000} />);
    expect(await screen.findByText('1.284')).toBeInTheDocument();
    await vi.advanceTimersByTimeAsync(1100);
    expect(await screen.findByRole('alert')).toHaveTextContent(/atualização falhou \(queda\)/i);
    expect(screen.getByText('1.284')).toBeInTheDocument();
    vi.useRealTimers();
  });
});
