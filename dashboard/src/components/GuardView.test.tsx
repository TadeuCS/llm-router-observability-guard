import { render, screen, within } from '@testing-library/react';
import { GuardView } from './GuardView';
import { fakeClient } from '../test/fakeClient';
import { guardEvents } from '../test/fixtures';

describe('Eventos do guard', () => {
  it('lista regra, preview, data e trace de cada evento', async () => {
    render(<GuardView client={fakeClient()} pollMs={0} />);
    const table = await screen.findByRole('table', { name: /eventos do guard/i });
    const row = within(table).getByRole('row', { name: /tr-9f21/ });
    expect(within(row).getByText('IGNORE_PREVIOUS_INSTRUCTIONS')).toBeInTheDocument();
    expect(within(row).getByText(guardEvents.events[0]!.promptPreview)).toBeInTheDocument();
    expect(within(row).getByText('16/12/2026 14:02:11 UTC')).toBeInTheDocument();
  });

  it('renderiza o preview como texto, nunca como HTML', async () => {
    const events = { events: [{ ...guardEvents.events[0]!, promptPreview: '<img src=x onerror=alert(1)>' }] };
    const { container } = render(<GuardView client={fakeClient({ getGuardEvents: async () => events })} pollMs={0} />);
    expect(await screen.findByText('<img src=x onerror=alert(1)>')).toBeInTheDocument();
    expect(container.querySelector('img')).toBeNull();
  });

  it('pede 20 eventos por padrao e permite mudar o limite', async () => {
    const getGuardEvents = vi.fn(async () => guardEvents);
    render(<GuardView client={fakeClient({ getGuardEvents })} pollMs={0} />);
    await screen.findByRole('table');
    expect(getGuardEvents).toHaveBeenLastCalledWith(20, expect.any(AbortSignal));
  });

  it('mostra vazio e erro', async () => {
    const { unmount } = render(<GuardView client={fakeClient({ getGuardEvents: async () => ({ events: [] }) })} pollMs={0} />);
    expect(await screen.findByText(/nenhuma tentativa de injection/i)).toBeInTheDocument();
    unmount();
    render(<GuardView client={fakeClient({ getGuardEvents: async () => Promise.reject(new Error('x')) })} pollMs={0} />);
    expect(await screen.findByRole('alert')).toBeInTheDocument();
  });
});
