export const environment = {
  production: false,
  apiUrl: 'http://172.22.127.104:8080/api',
  /**
   * Checkout links for Pro, one per plan, e.g. RevenueCat Web Purchase Links. "{id}" is replaced
   * by the account's anonymous billing id. Empty until the products are live: the paywall then
   * says so instead of offering a purchase.
   */
  purchaseLinks: { monthly: '', annual: '' }
};