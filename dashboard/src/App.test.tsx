import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { App } from './App';
import { fakeClient } from './test/fakeClient';

beforeEach(() => {
  localStorage.clear();
  document.documentElement.removeAttribute('data-theme');
});

describe('App', () => {
  it('abre na visao geral e navega pelas quatro telas', async () => {
    render(<App client={fakeClient()} />);
    expect(await screen.findByRole('heading', { name: 'Visão geral' })).toBeInTheDocument();
    for (const [name, heading] of [
      ['Latência por modelo', /latência por modelo/i],
      ['Circuit breakers', /circuit breakers/i],
      ['Guard', /eventos do guard/i],
    ] as const) {
      await userEvent.click(screen.getByRole('button', { name }));
      expect(await screen.findByRole('heading', { name: heading })).toBeInTheDocument();
      expect(screen.getByRole('button', { name })).toHaveAttribute('aria-current', 'page');
    }
  });

  it('tem link de pular para o conteudo e landmark main focavel', () => {
    render(<App client={fakeClient()} />);
    expect(screen.getByRole('link', { name: /pular para o conteúdo/i })).toHaveAttribute('href', '#conteudo');
    expect(screen.getByRole('main')).toHaveAttribute('id', 'conteudo');
  });

  it('alterna o tema e persiste a escolha', async () => {
    render(<App client={fakeClient()} />);
    await userEvent.click(screen.getByRole('button', { name: /tema escuro/i }));
    expect(document.documentElement).toHaveAttribute('data-theme', 'dark');
    expect(localStorage.getItem('theme')).toBe('dark');
    await userEvent.click(screen.getByRole('button', { name: /tema claro/i }));
    expect(document.documentElement).toHaveAttribute('data-theme', 'light');
  });

  it('usa o tema salvo ao iniciar', () => {
    localStorage.setItem('theme', 'dark');
    render(<App client={fakeClient()} />);
    expect(document.documentElement).toHaveAttribute('data-theme', 'dark');
  });

  it('segue prefers-color-scheme quando nao ha tema salvo', () => {
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: true } as MediaQueryList);
    render(<App client={fakeClient()} />);
    expect(document.documentElement).toHaveAttribute('data-theme', 'dark');
    vi.restoreAllMocks();
  });

  it('permite configurar o intervalo de polling', async () => {
    render(<App client={fakeClient()} />);
    const select = screen.getByRole('combobox', { name: /atualização automática/i });
    expect(select).toHaveValue('15000');
    await userEvent.selectOptions(select, '0');
    expect(select).toHaveValue('0');
  });

  it('anuncia a ultima atualizacao em regiao aria-live', async () => {
    render(<App client={fakeClient()} />);
    const live = await screen.findByRole('status', { name: /última atualização/i });
    expect(live).toHaveAttribute('aria-live', 'polite');
    expect(await within(live).findByText(/atualizado às/i)).toBeInTheDocument();
  });
});
