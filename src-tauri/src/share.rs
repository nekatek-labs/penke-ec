//! Panel "Compartir" de Windows para enviar el PDF firmado a WhatsApp, correo,
//! Teams, etc. WhatsApp no permite que otra app le pase un archivo por enlace,
//! pero sí se registra como destino del panel de Windows.

#[cfg(windows)]
mod win {
    use std::cell::RefCell;

    use windows::core::{AgileReference, Interface, HSTRING};
    use windows::ApplicationModel::DataTransfer::{DataRequestedEventArgs, DataTransferManager};
    use windows::Foundation::TypedEventHandler;
    use windows_collections::IIterable;
    use windows::Storage::{IStorageItem, StorageFile};
    use windows::Win32::Foundation::HWND;
    use windows::Win32::UI::Shell::IDataTransferManagerInterop;

    thread_local! {
        /// Manejador anterior, para no acumular uno por cada vez que se comparte.
        /// Siempre se usa desde el hilo de la ventana.
        static HANDLER: RefCell<Option<(DataTransferManager, i64)>> = const { RefCell::new(None) };
    }

    pub fn compartir(hwnd: HWND, ruta: &str) -> windows::core::Result<()> {
        let archivo = StorageFile::GetFileFromPathAsync(&HSTRING::from(ruta))?.get()?;
        let titulo = HSTRING::from(archivo.Name()?.to_string());
        let items: IIterable<IStorageItem> = vec![Some(archivo.cast::<IStorageItem>()?)].into();
        // El manejador debe ser Send; la referencia ágil permite usar la lista desde él
        let items = AgileReference::new(&items)?;

        let interop = windows::core::factory::<DataTransferManager, IDataTransferManagerInterop>()?;
        let dtm: DataTransferManager = unsafe { interop.GetForWindow(hwnd)? };

        if let Some((viejo, token)) = HANDLER.with(|h| h.borrow_mut().take()) {
            let _ = viejo.RemoveDataRequested(token);
        }
        let token = dtm.DataRequested(&TypedEventHandler::new(
            move |_, args: windows::core::Ref<'_, DataRequestedEventArgs>| {
                if let Some(args) = args.as_ref() {
                    let data = args.Request()?.Data()?;
                    data.Properties()?.SetTitle(&titulo)?;
                    data.SetStorageItemsReadOnly(&items.resolve()?)?;
                }
                Ok(())
            },
        ))?;
        HANDLER.with(|h| *h.borrow_mut() = Some((dtm, token)));

        unsafe { interop.ShowShareUIForWindow(hwnd) }
    }
}

/// Abre el panel Compartir de Windows con el PDF indicado. Solo PDFs existentes.
/// Es síncrono a propósito: Tauri lo ejecuta en el hilo principal, que es el de la ventana.
#[tauri::command]
pub fn compartir_pdf(window: tauri::WebviewWindow, ruta: String) -> Result<(), String> {
    let path = std::path::Path::new(&ruta);
    let es_pdf = path
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.eq_ignore_ascii_case("pdf"))
        .unwrap_or(false);
    if !es_pdf {
        return Err("Solo se pueden compartir archivos PDF".to_string());
    }
    if !path.is_file() {
        return Err(format!("not found: {}", ruta));
    }
    #[cfg(windows)]
    {
        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        win::compartir(windows::Win32::Foundation::HWND(hwnd.0 as _), &ruta)
            .map_err(|e| e.message().to_string())
    }
    #[cfg(not(windows))]
    {
        let _ = window;
        Err("NO_SHARE: el panel Compartir solo está disponible en Windows".to_string())
    }
}
