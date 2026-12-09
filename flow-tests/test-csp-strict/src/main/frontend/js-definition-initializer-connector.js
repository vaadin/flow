// Called only by an element initializer, which loads it for the response that
// sends the initializer.
window.jsDefinitionInitializerConnectorLoaded = true;

export function initLazy(element) {
  element.$connector = {
    setStatus(status) {
      element.dataset.status = status;
    }
  };
  element.dataset.status = 'initialized';
}
