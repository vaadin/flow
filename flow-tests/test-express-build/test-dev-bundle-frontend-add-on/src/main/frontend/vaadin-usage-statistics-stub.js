// Stands in for @vaadin/vaadin-usage-statistics, which a Flow only
// application does not pull in. The vaadin:uncomment-usage-stats build plugin
// takes the code below out of its comment. See DevBundleSourceMapsIT.
function maybeGatherAndSendStats() {
  /** vaadin-dev-mode:start
  console.log('vaadin-usage-statistics-stub');
  vaadin-dev-mode:end **/
}

// Keeps the module, and with it the comment, out of reach of tree shaking
window.vaadinUsageStatisticsStub = maybeGatherAndSendStats;
