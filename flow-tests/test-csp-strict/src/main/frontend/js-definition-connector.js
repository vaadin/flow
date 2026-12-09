// Called through a JsModuleInvokers definition of a view, and set up for the
// calls that follow in the same round trip.

export function initLazy(element) {
  element.$connector = {
    setStatus(status) {
      element.dataset.status = status;
    }
  };
}
