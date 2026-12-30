// Called through a JsModuleInvokers definition of a view, whose chunk loads
// and registers this module, so a call runs before the calls that follow it.
window.jsDefinitionConnectorLoaded = true;

export function initLazy(element) {
  element.$connector = {
    setStatus(status) {
      element.dataset.status = status;
    }
  };
}
