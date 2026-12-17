import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ErrorBoundary } from './ErrorBoundary';

let explode = true;
const Bomb = () => {
  if (explode) throw new Error('x');
  return <p>ok</p>;
};

describe('ErrorBoundary', () => {
  it('mostra alerta quando a tela quebra e recupera ao tentar de novo', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
    render(
      <ErrorBoundary>
        <Bomb />
      </ErrorBoundary>,
    );
    expect(screen.getByRole('alert')).toHaveTextContent(/algo deu errado/i);
    explode = false;
    await userEvent.click(screen.getByRole('button', { name: /tentar novamente/i }));
    expect(screen.getByText('ok')).toBeInTheDocument();
    vi.restoreAllMocks();
  });
});
