// Registered only by the chunk of the view that reaches its definition, so a
// call from another view loads it on the call.
export function initLazy(element) {
  element.$connector = {
    setStatus(status) {
      element.dataset.status = status;
    }
  };
  element.dataset.status = 'initialized';
}
