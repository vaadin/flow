import { usageStatistics } from '@vaadin/vaadin-usage-statistics/vaadin-usage-statistics.js';

// Lets the test run the usage statistics of the published package, which the
// dev server serves through the vaadin:uncomment-usage-stats build plugin
window.runUsageStatistics = usageStatistics;
