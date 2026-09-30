import { Component, type ErrorInfo, type ReactNode } from "react";
import { AlertTriangle, RotateCcw, Home } from "lucide-react";

interface Props {
  children: ReactNode;
  /** Se ejecuta al pulsar "Ir al inicio"; si no se indica, recarga la aplicación. */
  onGoHome?: () => void;
  /** Cambiar esta clave (p. ej. la ruta) limpia el error al navegar. */
  resetKey?: string;
}

interface State {
  error: Error | null;
}

/**
 * Evita que un error de renderizado deje la ventana en blanco: muestra qué
 * pasó y ofrece una salida. Los documentos y certificados no se ven afectados.
 */
export class ErrorBoundary extends Component<Props, State> {
  state: State = { error: null };

  static getDerivedStateFromError(error: Error): State {
    return { error };
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error("Error de interfaz", error, info.componentStack);
  }

  componentDidUpdate(prev: Props) {
    if (this.state.error && prev.resetKey !== this.props.resetKey) this.setState({ error: null });
  }

  render() {
    if (!this.state.error) return this.props.children;
    return (
      <div role="alert" className="max-w-lg mx-auto mt-16 bg-white rounded-2xl border border-slate-200 shadow-sm p-8 text-center">
        <div className="w-12 h-12 rounded-full bg-amber-50 flex items-center justify-center mx-auto mb-4">
          <AlertTriangle size={22} className="text-amber-600" aria-hidden />
        </div>
        <h1 className="text-lg font-bold text-slate-800">Esta pantalla tuvo un problema</h1>
        <p className="text-sm text-slate-600 mt-2 leading-relaxed">
          No se firmó ni modificó ningún documento. Puedes volver a intentarlo o regresar al inicio.
        </p>
        <p className="text-xs text-slate-500 font-mono mt-4 break-words">{this.state.error.message}</p>
        <div className="flex justify-center gap-3 mt-6">
          <button
            onClick={() => this.setState({ error: null })}
            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl border border-slate-200 text-sm font-medium text-slate-700 hover:bg-slate-50"
          >
            <RotateCcw size={14} aria-hidden /> Reintentar
          </button>
          <button
            onClick={() => (this.props.onGoHome ? (this.setState({ error: null }), this.props.onGoHome()) : window.location.reload())}
            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-sm font-semibold text-white"
          >
            <Home size={14} aria-hidden /> Ir al inicio
          </button>
        </div>
      </div>
    );
  }
}
