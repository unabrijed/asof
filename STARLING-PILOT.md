# Starling customer balances for AsOf

**Decision for the pilot · 22 December 2026**

Keep the existing offline app offline. Use the Android demo only with fictional customers. For a first UK pilot with real customers, ask a regulated account information service provider (AISP) to assess the service before building a live connector. The proposed pilot would cover one UK Starling personal GBP account per customer.

## What needs approval

[Starling’s production FAQ](https://developer.starlingbank.com/faq) describes two direct routes to other customers’ data, regulated third-party access and an approved Marketplace partnership. For balance reads the relevant permission is account information. [Starling’s partner guide](https://developer.starlingbank.com/partner) describes its review process. Marketplace approval alone does not settle which UK permissions AsOf needs.

Because AsOf would show the customer their own balance history, establish who provides the regulated service, who contracts with the customer and who handles complaints and consent. Under an agency arrangement, confirm the principal’s responsibilities and any required registration before launch. A data API subscription alone cannot answer these questions. See the [FCA’s guidance on agency models](https://www.fca.org.uk/firms/agency-models-under-psd2) and [registration for account information services](https://www.fca.org.uk/firms/apply-emoney-payment-institution/raisp).

## First enquiry

[Yapily lists Starling Bank](https://status-institutions.yapily.com/) and [describes an agent model](https://www.yapily.com/blog/how-to-become-an-aisp). Coverage for this specific service, eligibility and pricing are unconfirmed. The following text is ready to use with [Yapily Connect](https://www.yapily.com/product/yapilyconnect).

**Subject — UK Starling balance access for an offline journal**

Hello,

We’re building AsOf, a mobile journal that lets people see their last saved balance during a bank outage. We’re exploring a UK pilot for Starling personal accounts. We have a sandbox integration and are seeking a regulated partner before handling live customer data.

With explicit consent, we would let a customer choose one GBP account and save a dated balance on their phone. We propose one optional daily refresh and user-initiated refreshes, with encrypted local history for the latest 30 recorded days. We want to avoid transaction history, payment initiation and full account numbers.

Could you confirm the following?

- Can you act as the regulated provider for this customer-facing service? What entity, jurisdiction, registration and onboarding requirements apply to us?
- Do you support Starling UK personal account selection and balance reads without transaction access? Which balance types, timestamps and background refresh limits are available?
- Can users keep dated snapshots offline? What must happen to previously saved entries on expiry, revocation or disconnection?
- How would consent renewal, deletion, support and complaints work? What data must pass through or remain on our servers?
- What are the minimum fees, pilot pricing and lead time for a small launch?

Thank you,\
The AsOf team

## Direct enquiry to Starling

**To** [Starling developer support](mailto:developer@starlingbank.com)\
**Subject — Eligibility for read-only Starling customer balances**

Hello,

We’re testing AsOf, an offline balance journal, in your developer sandbox. We want UK customers to choose a GBP account and explicitly approve read-only balance snapshots. The phone would keep the latest 30 recorded days encrypted for offline viewing. We would request only `account-list:read` and `balance:read`.

Would you consider this use case for Marketplace access, or should we proceed through an approved account information provider? What review, permissions and security evidence would you require for a small pilot? Do your terms permit daily background reads and offline display of historical snapshots after consent expires?

Thank you,\
The AsOf team

## Verification before a pilot

1. In AsOf Demo, choose **United Kingdom → Starling Bank**. Leave the reference blank and **Name, number and sort code** off. Approve a simulated GBP customer, return to the same phone, unlock and tap **Finish connecting** within five minutes.
2. Compare cleared and effective amounts separately with the simulator. Change the test balance, refresh, verify same-day replacement and reopen offline. Test denial, consent expiry, revocation and a later scheduled read. Record outcomes without identifiers, authorization URLs, tokens or balances.
3. Confirm the responsible provider, permissions, user disclosures and retention rules in writing. Verify the principal and relevant permissions on the [FCA register](https://register.fca.org.uk/).
4. Design the live connection separately from the public sandbox. Follow the chosen provider’s production authorization and credential storage requirements. Review logging, disconnection, deletion, consent renewal and failure handling. Never ask customers for personal access tokens.
5. Show the last successful reading with its timestamp and source. A failed refresh must preserve the previous timestamp. Clearly identify stale data and distinguish the device receipt time from any bank-supplied balance time.
