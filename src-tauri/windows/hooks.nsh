; Hooks del instalador NSIS de Penké.
;
; El backend (y el servidor MCP que lanzan Claude, Codex o Cursor) corren con
; el Java incluido en $INSTDIR\runtime. Si alguno sigue vivo, Windows bloquea
; runtime\bin\java.dll y el instalador falla con "Error opening file for
; writing". Antes de copiar o borrar archivos se cierran solo los procesos
; Java que corren desde esa carpeta; cualquier otro Java del equipo no se toca.

!macro PENKE_CERRAR_JAVA_PROPIO
  DetailPrint "Cerrando procesos de Penké que usan su Java incluido..."
  nsExec::ExecToLog `powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -Command "Get-Process java,javaw -ErrorAction SilentlyContinue | Where-Object { $$_.Path -like '$INSTDIR\runtime\*' } | Stop-Process -Force -ErrorAction SilentlyContinue"`
  Pop $0
  Sleep 800
!macroend

!macro NSIS_HOOK_PREINSTALL
  !insertmacro PENKE_CERRAR_JAVA_PROPIO
!macroend

!macro NSIS_HOOK_PREUNINSTALL
  !insertmacro PENKE_CERRAR_JAVA_PROPIO
!macroend
