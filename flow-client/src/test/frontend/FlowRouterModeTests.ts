import { expect } from '@open-wc/testing';

import { ConnectionState, ConnectionStateStore } from '../../main/frontend/ConnectionState';
import { Flow } from '../../main/frontend/Flow';

const $wnd = window as any;

// Runs in a page of its own, so that no other suite has started Flow's
// history handling before
describe('Flow history handling by router', () => {
  let originalUrl: string;

  before(() => {
    originalUrl = window.location.href;
    $wnd.Vaadin = { connectionState: new ConnectionStateStore(ConnectionState.CONNECTION_LOST) };
  });

  after(() => {
    window.history.replaceState(null, '', originalUrl);
    delete $wnd.Vaadin;
  });

  function start(context: object) {
    // Only the start of the action matters here, not the offline view it shows
    new Flow().serverSideRoutes[0].action(context as any).catch(() => undefined);
  }

  it('should leave the history API alone in React mode', async () => {
    start({ pathname: '/react', search: '' });

    expect(Object.prototype.hasOwnProperty.call(window.history, 'pushState')).to.be.false;
    window.history.pushState(null, '', '/react-first');
    window.history.pushState(null, '', '/react-second');
    expect(window.history.state).to.equal(null);

    const popstate = new Promise((resolve) => window.addEventListener('popstate', resolve, { once: true }));
    window.history.back();
    await popstate;
    expect(window.history.state).to.equal(null);
  });

  it('should give entries a position with vaadin-router', () => {
    start({ pathname: '/vaadin-router', search: '', next: async () => undefined });

    window.history.pushState(null, '', '/vaadin-router-entry');
    expect(window.history.state.vaadinHistoryPosition).to.be.an('object');
  });
});
