// Called from a view that does not use its definition, which loads it for the
// response that makes the call.
window.jsDefinitionOtherViewConnectorLoaded = true;

export function initLazy(element) {
  element.$connector = {
    setStatus(status) {
      element.dataset.status = status;
    }
  };
  element.dataset.status = 'initialized';
}
