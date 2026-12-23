/// <reference lib="webworker" />

self.__WB_DISABLE_DEV_LOGS = true;

self.importScripts('sw-runtime-resources-precache.js');
import { clientsClaim, cacheNames, WorkboxPlugin } from 'workbox-core';
import { matchPrecache, precacheAndRoute, getCacheKeyForURL } from 'workbox-precaching';
import { NavigationRoute, registerRoute } from 'workbox-routing';
import { PrecacheEntry } from 'workbox-precaching/_types';
import { NetworkOnly, NetworkFirst } from 'workbox-strategies';

declare var self: ServiceWorkerGlobalScope & {
  __WB_MANIFEST: Array<PrecacheEntry>;
  __WB_DISABLE_DEV_LOGS: boolean;
  additionalManifestEntries?: Array<PrecacheEntry>;
  additionalNetworkFirstUrls?: Array<string>;
};

// No skipWaiting(): a worker of a new build waits until the pages of the
// previous build are closed. Activating right away would remove the previous
// build's files from the precache while those pages still load from it.
clientsClaim();

// The worker only serves GET requests, but every request of a controlled page
// is dispatched to its fetch handler. Chromium can drop the beacon a page sends
// while it is reloaded, the one that closes its UI on the server, when that
// beacon has to pass through the worker. A static route sends POST requests,
// the UIDL and push requests among them, to the network without starting the
// worker, in the browsers that support static routing.
self.addEventListener('install', (event) => {
  const routerEvent = event as ExtendableEvent & {
    addRoutes?: (rules: Array<{ condition: { requestMethod: string }; source: 'network' }>) => Promise<void>;
  };
  if (routerEvent.addRoutes) {
    // A rule the browser rejects only leaves POST requests going through the
    // fetch handler as before, so it must not fail the installation.
    event.waitUntil(
      routerEvent.addRoutes([{ condition: { requestMethod: 'POST' }, source: 'network' }]).catch(() => undefined)
    );
  }
});

declare var OFFLINE_PATH: string; // defined by Webpack/Vite

declare global {
  interface ImportMeta {
    readonly env: {
      readonly MODE: string;
      readonly BASE_URL: string;
      readonly PROD: boolean;
      readonly DEV: boolean;
      readonly SSR: boolean;
    } & Readonly<Record<string, string>>;
  }
}

// Combine manifest entries injected at compile-time by Webpack/Vite
// with ones that Flow injects at runtime through `sw-runtime-resources-precache.js`.
let manifestEntries: PrecacheEntry[] = self.__WB_MANIFEST || [];
// If injected entries contains element for root, then discard the one from Flow
// may only happen when running in development mode, but after a frontend build
let hasRootEntry = manifestEntries.findIndex((entry) => entry.url === '.') >= 0;
if (self.additionalManifestEntries?.length) {
  manifestEntries.push(...self.additionalManifestEntries.filter((entry) => entry.url !== '.' || !hasRootEntry));
}

const offlinePath = OFFLINE_PATH;

// Compute the registration scope path.
// Example: http://localhost:8888/scope-path/sw.js => /scope-path/
const scope = new URL(self.registration.scope);

// Resources that Flow serves through a StreamResource or a DownloadHandler,
// such as file downloads. They are never cached and the offline fallback is no
// use for them, so they are left to the browser. Streaming a long download
// through the service worker fails in browsers that stop an idle worker, as
// Firefox does.
const dynamicResourcePathPrefix = `${scope.pathname}VAADIN/dynamic/`;
const dynamicResourcePath = new RegExp(`^${dynamicResourcePathPrefix.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}`);

// The offline stub served by PwaHandler, rendered by the Flow client within an
// <iframe> in the app shell when a server view cannot be reached.
const offlineStubPath = `${scope.pathname}offline-stub.html`;

/**
 * Replaces <base href> in pre-cached response HTML with the service worker’s
 * scope URL.
 *
 * @param response HTML response to modify
 * @returns modified response
 */
async function rewriteBaseHref(response: Response) {
  const html = await response.text();
  return new Response(html.replace(/<base\s+href=[^>]*>/, `<base href="${self.registration.scope}">`), response);
}

// Matches the frame-ancestors directive of a content security policy.
const frameAncestorsDirective = /^\s*frame-ancestors(\s|$)/i;

/**
 * Adds the same origin to the source list of a frame-ancestors directive,
 * leaving the origins that the deployment allows in place.
 *
 * @param directive frame-ancestors directive to extend
 * @returns directive that allows the same origin as well
 */
function allowSelfAsAncestor(directive: string) {
  const sources = directive
    .trim()
    .split(/\s+/)
    .slice(1)
    // 'none' is only valid as the single source of a list, so it gives way to
    // the same origin.
    .filter((source) => source.toLowerCase() !== "'none'");
  if (sources.some((source) => source.toLowerCase() === "'self'")) {
    // Keep the directive as it is, so that a policy that needs no rewrite is
    // recognizable by comparing it with the original one.
    return directive;
  }
  sources.unshift("'self'");
  return `${directive.match(/^\s*/)![0]}frame-ancestors ${sources.join(' ')}`;
}

/**
 * Rewrites a content security policy so that framing by the same origin is
 * allowed on top of whatever the policy already allows.
 *
 * @param contentSecurityPolicy policy served for the offline stub
 * @returns policy that allows the same origin to frame the offline stub
 */
function allowSelfAsAncestorInPolicy(contentSecurityPolicy: string) {
  // Of a content security policy, only frame-ancestors prevents framing,
  // the other directives are served as they are.
  return contentSecurityPolicy
    .split(',')
    .map((policy) =>
      policy
        .split(';')
        .map((directive) => (frameAncestorsDirective.test(directive) ? allowSelfAsAncestor(directive) : directive))
        .join(';')
    )
    .join(',');
}

/**
 * Allows framing of a document by the same origin, instead of denying it
 * altogether.
 *
 * The offline stub is rendered in a same-origin iframe, but the response served
 * for it carries the headers of the origin server, which are stored in the
 * pre-cache as well. A security filter, a reverse proxy or a CDN commonly adds
 * `X-Frame-Options: DENY` to every response, in which case the browser displays
 * its own error page instead of the offline stub. Adding the same origin,
 * rather than restricting the headers to it, keeps a third party page from
 * framing the stub without dropping the ancestors that the deployment allows
 * for the application itself.
 *
 * @param response response to serve for the offline stub
 * @returns response the app shell is allowed to render within an iframe
 */
async function allowSameOriginFraming(response: Response) {
  const frameOptions = response.headers.get('X-Frame-Options');
  const contentSecurityPolicy = response.headers.get('Content-Security-Policy');
  // A policy that already allows the same origin comes back unchanged, so the
  // comparison also tells whether there is a frame-ancestors directive at all.
  const framingPolicy = contentSecurityPolicy === null ? null : allowSelfAsAncestorInPolicy(contentSecurityPolicy);
  if (frameOptions === null && framingPolicy === contentSecurityPolicy) {
    return response;
  }

  const headers = new Headers(response.headers);
  if (frameOptions !== null) {
    // X-Frame-Options has no source list to extend, and is ignored altogether
    // when the policy has a frame-ancestors directive.
    headers.set('X-Frame-Options', 'SAMEORIGIN');
  }
  if (framingPolicy !== null) {
    headers.set('Content-Security-Policy', framingPolicy);
  }

  return new Response(await response.blob(), {
    status: response.status,
    statusText: response.statusText,
    headers
  });
}

/**
 * Returns true if the given URL is included in the manifest, otherwise false.
 */
function isManifestEntryURL(url: URL) {
  return manifestEntries.some((entry) => getCacheKeyForURL(entry.url) === getCacheKeyForURL(`${url}`));
}

/**
 * A workbox plugin that checks and updates the network connection status
 * on every fetch request.
 */
let connectionLost = false;
function checkConnectionPlugin(): WorkboxPlugin {
  return {
    async fetchDidFail() {
      connectionLost = true;
    },
    async fetchDidSucceed({ response }) {
      connectionLost = false;
      return response;
    }
  };
}

const networkOnly = new NetworkOnly({
  plugins: [checkConnectionPlugin()]
});
const networkFirst = new NetworkFirst({
  plugins: [checkConnectionPlugin()]
});

if (import.meta.env.DEV) {
  self.addEventListener('activate', (event) => {
    event.waitUntil(caches.delete(cacheNames.runtime));
  });

  // Cache /VAADIN/* resources in dev mode. Ensure the Vite specific URLs on another port are not handled to avoid excessive logging.
  // Precached files of a dev bundle are left to the precache route: after a
  // rebuild the server no longer has them, but the app shell served from the
  // precache still references them.
  registerRoute(
    ({ url }) =>
      url.port === scope.port &&
      url.pathname.startsWith(`${scope.pathname}VAADIN/`) &&
      !url.pathname.startsWith(dynamicResourcePathPrefix) &&
      !isManifestEntryURL(url),
    networkFirst
  );
}

registerRoute(
  new NavigationRoute(
    async (context) => {
      async function serveOfflineFallback() {
        const response = await matchPrecache(offlinePath);
        return response ? rewriteBaseHref(response) : undefined;
      }

      function serveResourceFromCache() {
        // Always serve the offline fallback at the scope path.
        if (context.url.pathname === scope.pathname) {
          return serveOfflineFallback();
        }

        if (isManifestEntryURL(context.url)) {
          return matchPrecache(context.request);
        }

        return serveOfflineFallback();
      }

      async function serveNavigationRequest() {
        // Try to serve the resource from the cache when offline is detected.
        if (!self.navigator.onLine) {
          const response = await serveResourceFromCache();
          if (response) {
            return response;
          }
        }

        // Sometimes navigator.onLine is not reliable,
        // try to serve the resource from the cache also in the case of a network failure.
        try {
          return await networkOnly.handle(context);
        } catch (error) {
          const response = await serveResourceFromCache();
          if (response) {
            return response;
          }
          throw error;
        }
      }

      const response = await serveNavigationRequest();
      // Only the offline stub is served as frameable, so that a third party page
      // cannot frame the application itself.
      return context.url.pathname === offlineStubPath ? allowSameOriginFraming(response) : response;
    },
    { denylist: [dynamicResourcePath] }
  )
);

// URLs that Flow serves without a content hash, so their contents can change
// under a stable URL. Precaching is cache-first, which would pin the first
// version seen, so these go through network-first instead: fetch from the
// network and refresh the cache on success, falling back to the cached copy
// when offline. Registered before precacheAndRoute so it wins in the router's
// registration order.
if (self.additionalNetworkFirstUrls?.length) {
  const networkFirstUrls = new Set(self.additionalNetworkFirstUrls.map((url) => new URL(url, self.location.href).href));
  registerRoute(({ url }) => networkFirstUrls.has(url.href), networkFirst);
}

precacheAndRoute(manifestEntries);

self.addEventListener('message', (event) => {
  if (typeof event.data !== 'object' || !('method' in event.data)) {
    return;
  }

  // JSON-RPC request handler for ConnectionStateStore
  if (event.data.method === 'Vaadin.ServiceWorker.isConnectionLost' && 'id' in event.data) {
    event.source?.postMessage({ id: event.data.id, result: connectionLost }, []);
  }

  // Sent by the dev server when sw.ts has been edited, to apply the rebuilt
  // worker without closing the open pages. Not handled in production, where a
  // new worker must wait until the pages of the previous build are closed.
  if (import.meta.env.DEV && event.data.method === 'Vaadin.ServiceWorker.skipWaiting') {
    self.skipWaiting();
  }
});

// Handle web push

self.addEventListener('push', (e) => {
  const data = e.data?.json();
  if (data) {
    self.registration.showNotification(data.title, data.options);
  }
});

self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  e.waitUntil(focusOrOpenWindow());
});

/**
 * Brings the application to the front: focuses a window that already shows it,
 * or opens one at the service worker's scope, which is the application's root
 * URL including any context path.
 */
async function focusOrOpenWindow() {
  const url = self.registration.scope;

  // Only the windows this service worker controls are matched, so every one
  // of them belongs to the application.
  const allWindows = await self.clients.matchAll({
    type: 'window'
  });
  const appWindow = allWindows.find((w) => w.url === url) ?? allWindows[0];

  if (appWindow) {
    return appWindow.focus();
  } else {
    return self.clients.openWindow(url);
  }
}
