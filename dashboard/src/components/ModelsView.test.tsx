import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ModelsView } from './ModelsView';
import { fakeClient } from '../test/fakeClient';
import { models } from '../test/fixtures';

describe('Latencia por modelo', () => {
  it('mostra a tabela com p50, p95, requests, custo e economia', async () => {
    render(<ModelsView client={fakeClient()} pollMs={0} />);
    const table = await screen.findByRole('table', { name: /latência por modelo/i });
    const row = within(table).getByRole('row', { name: /llama-3\.3-70b/ });
    expect(within(row).getByText('420 ms')).toBeInTheDocument();
    expect(within(row).getByText('1,1 s')).toBeInTheDocument();
    expect(within(row).getByText('900')).toBeInTheDocument();
    expect(within(row).getByText('US$ 42,50')).toBeInTheDocument();
  });

  it('mostra o grafico SVG com descricao acessivel e uma barra por modelo e percentil', async () => {
    render(<ModelsView client={fakeClient()} pollMs={0} />);
    const chart = await screen.findByRole('img', { name: /gráfico de latência/i });
    expect(chart.querySelectorAll('rect[data-percentile]')).toHaveLength(models.models.length * 2);
    expect(chart).toHaveAccessibleDescription(/tabela abaixo/i);
  });

  it('tem seletor de janela com 24h marcada por padrao e busca de novo ao trocar', async () => {
    const getModels = vi.fn(async (w = '24h') => ({ ...models, window: w }));
    render(<ModelsView client={fakeClient({ getModels })} pollMs={0} />);
    expect(await screen.findByRole('radio', { name: '24h' })).toBeChecked();
    await userEvent.click(screen.getByRole('radio', { name: '7d' }));
    expect(screen.getByRole('radio', { name: '7d' })).toBeChecked();
    await screen.findByRole('table');
    expect(getModels).toHaveBeenLastCalledWith('7d', expect.any(AbortSignal));
  });

  it('marca modelos com erros e calcula a taxa de erro', async () => {
    render(<ModelsView client={fakeClient()} pollMs={0} />);
    const row = await screen.findByRole('row', { name: /llama-3\.3-70b/ });
    expect(within(row).getByText('12 (1,3%)')).toBeInTheDocument();
  });

  it('mostra vazio sem modelos na janela', async () => {
    render(<ModelsView client={fakeClient({ getModels: async () => ({ window: '1h', models: [] }) })} pollMs={0} />);
    expect(await screen.findByText(/nenhum modelo recebeu requisições/i)).toBeInTheDocument();
  });

  it('mostra erro', async () => {
    render(<ModelsView client={fakeClient({ getModels: async () => Promise.reject(new Error('falhou')) })} pollMs={0} />);
    expect(await screen.findByRole('alert')).toHaveTextContent('falhou');
  });
});

describe('Latencia por modelo: nomes longos e sem requisicoes', () => {
  it('trunca nome longo no grafico e evita divisao por zero na taxa de erro', async () => {
    const long = { ...models.models[0]!, model: 'm'.repeat(50), requests: 0, errors: 0 };
    render(<ModelsView client={fakeClient({ getModels: async () => ({ window: '24h', models: [long] }) })} pollMs={0} />);
    expect(await screen.findByText('m'.repeat(33) + '…')).toBeInTheDocument();
    expect(screen.getByText('0 (0%)')).toBeInTheDocument();
  });
});
