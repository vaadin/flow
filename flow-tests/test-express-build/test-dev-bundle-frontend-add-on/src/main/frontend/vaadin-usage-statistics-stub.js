// Stands in for @vaadin/vaadin-usage-statistics, which a Flow only
// application does not pull in. The vaadin:uncomment-usage-stats build plugin
// takes the code below out of its comments, each one on its own. The second
// comment has the /*! form that the published package uses. See
// DevBundleSourceMapsIT.
function maybeGatherAndSendStats() {
  /** vaadin-dev-mode:start
  window.vaadinUsageStatisticsStubRun = true;
  vaadin-dev-mode:end **/
  /*! vaadin-dev-mode:start
  window.vaadinUsageStatisticsStubSecondRun = true;
  vaadin-dev-mode:end **/
}

// Keeps the module out of reach of tree shaking, and lets the test run it
window.vaadinUsageStatisticsStub = maybeGatherAndSendStats;
