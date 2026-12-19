// The connector class of ConnectorView, created by Element.initializeConnector
// for each DOM node of the element and stored in a property of it.
export default class StatusConnector {
  constructor(element) {
    this.element = element;
    element.dataset.created = String(Number(element.dataset.created || 0) + 1);
  }

  setStatus(status) {
    this.element.textContent = `${status} by the connector`;
  }
}
