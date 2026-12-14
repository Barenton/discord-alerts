/**
 * Supported server integration API. Compile against discord-alerts-api and let the
 * installed mod provide it at runtime. Optional consumers must guard class loading
 * when the mod is absent. Start namespaces with your mod ID, then use dotted event
 * names such as economy.tax.updated. Delivery is asynchronous and best effort.
 */
package io.github.barenton.discordalerts.api;
