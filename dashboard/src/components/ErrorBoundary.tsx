import { Component, type ReactNode } from 'react';

/** Isola falhas de renderizacao de uma tela para nao derrubar o dashboard inteiro. */
export class ErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  render() {
    if (!this.state.failed) return this.props.children;
    return (
      <div role="alert" className="state state-error">
        <p>Algo deu errado ao exibir esta tela.</p>
        <button type="button" onClick={() => this.setState({ failed: false })}>
          Tentar novamente
        </button>
      </div>
    );
  }
}
