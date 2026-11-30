// Called through a JsModuleInvokers definition, with this module as `this`.
window.jsDefinitionModuleLoaded = true;

export const greeting = 'initialized';

export function initLazy(element, suffix) {
  element.textContent = this.greeting + ' ' + suffix;
}
