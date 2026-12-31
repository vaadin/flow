import { expect } from '@open-wc/testing';

describe('No routes page', () => {
  it('fits a viewport tall enough for all the getting started content', async () => {
    const frame = document.createElement('iframe');
    frame.width = '1024';
    frame.height = '768';
    const loaded = new Promise<void>((resolve) => {
      frame.onload = () => resolve();
    });
    frame.src = '/flow-server/no-routes.html';
    document.body.appendChild(frame);
    try {
      await loaded;
      const page = frame.contentDocument!;
      expect(page.querySelector('#outlet h3')?.textContent).to.equal('No views found');
      const root = page.documentElement;
      expect(root.scrollHeight, 'page height').to.equal(root.clientHeight);
    } finally {
      frame.remove();
    }
  });
});
