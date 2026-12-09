// Imported only through @JsDefinitionImport, so the production build puts it in
// the chunk of the view that reaches the definition, as for a @JsModule.
window.jsDefinitionImportLoaded = true;

export default function describe(status) {
  return 'described ' + status;
}

export function shout(text) {
  return text.toUpperCase();
}
