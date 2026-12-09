// Registered only by the chunk of the view that reaches its definition, so a
// call while another view is shown fails, as for a @JsModule.
export function initLazy(element) {
  element.$connector = {
    setStatus(status) {
      element.dataset.status = status;
    }
  };
  element.dataset.status = 'initialized';
}
