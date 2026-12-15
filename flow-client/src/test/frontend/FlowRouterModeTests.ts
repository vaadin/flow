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
    $wnd.Vaadin = { connectionState: new ConnectionStateStore(ConnectionState.CONNECTED) };
  });

  after(() => {
    window.history.replaceState(null, '', originalUrl);
    delete $wnd.Vaadin;
  });

  it('should leave the history API alone when the React Router integration turns it off', async () => {
    new Flow({ trackHistory: false });

    expect(Object.prototype.hasOwnProperty.call(window.history, 'pushState')).to.be.false;
    window.history.pushState(null, '', '/react-first');
    window.history.pushState(null, '', '/react-second');
    expect(window.history.state).to.equal(null);

    const popstate = new Promise((resolve) => window.addEventListener('popstate', resolve, { once: true }));
    window.history.back();
    await popstate;
    expect(window.history.state).to.equal(null);
  });

  it('should give entries a position by default', () => {
    new Flow();

    window.history.pushState(null, '', '/vaadin-router-entry');
    expect(window.history.state.vaadinHistoryPosition).to.be.an('object');
  });
});
