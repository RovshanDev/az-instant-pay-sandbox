'use strict';
(() => {
    const $ = id => document.getElementById(id);
    const azn = value => Number(value).toFixed(2) + ' AZN';
    const REASONS = {
        INSUFFICIENT_FUNDS: 'balans çatmır', AMOUNT_LIMIT_EXCEEDED: 'bir ödəniş limitindən çoxdur', DEBIT_LIMIT_EXCEEDED: 'bankın limiti dolub',
        PAYER_DECLINED: 'siz imtina etdiniz', EXPIRED: 'sorğunun vaxtı keçib', QR_EXPIRED: 'QR kodun vaxtı keçib', BANK_UNAVAILABLE: 'bank cavab vermir'
    };
    let payer = null;

    async function call(path, body, idempotencyKey) {
        const response = await fetch('/api/v1/sandbox/' + path, {
            method: body === undefined ? 'GET' : 'POST',
            headers: {'X-Api-Key': $('key').value, 'Content-Type': 'application/json', ...(idempotencyKey ? {'Idempotency-Key': idempotencyKey} : {})},
            body: body ? JSON.stringify(body) : undefined
        });
        const data = await response.json();
        if (!response.ok) throw new Error(response.status === 401 ? 'API açarı səhvdir.' : data.detail || 'Xəta ' + response.status);
        return data;
    }

    const say = text => { $('message').textContent = text; };
    const result = p => p.status === 'COMPLETED' ? `Ödənildi: ${azn(p.amount)}.` : `Ödənilmədi: ${REASONS[p.rejectReason] || p.rejectReason}.`;

    async function refresh() {
        payer = await call('payers/PHONE/' + encodeURIComponent($('phone').value));
        $('home').hidden = false;
        $('holder').textContent = `${payer.holderName}, ${payer.bankCode}`;
        $('balance').textContent = azn(payer.balance);
        $('requests').replaceChildren(...payer.requests.map(request => {
            const li = document.createElement('li');
            const amount = document.createElement('strong');
            amount.textContent = azn(request.amount);
            const who = document.createElement('p');
            who.textContent = `${request.payee}${request.reference ? ', ' + request.reference : ''}`;
            const actions = document.createElement('div');
            actions.className = 'actions';
            for (const [text, verb, cls] of [['İmtina et', 'decline', ''], ['Təsdiqlə', 'approve', 'primary']]) {
                const button = document.createElement('button');
                button.textContent = text;
                button.className = cls;
                button.addEventListener('click', () => run(async () => say(result(await call(`payment-requests/${request.id}/${verb}`, null)))));
                actions.append(button);
            }
            li.append(amount, who, actions);
            return li;
        }));
        if (!payer.requests.length) {
            const p = document.createElement('p');
            p.className = 'muted';
            p.textContent = 'Sorğu yoxdur. Yeni sorğu özü görünəcək.';
            $('requests').append(p);
        }
    }

    async function run(work) {
        try {
            await work();
            await refresh();
        } catch (e) {
            say(e.message);
        }
    }

    $('login').addEventListener('submit', event => { event.preventDefault(); say(''); run(async () => {}); });
    $('qr').addEventListener('submit', event => {
        event.preventDefault();
        run(async () => {
            const amount = $('amount').value;
            const paid = await call('qr-payments', {debtorIban: payer.iban, qrPayload: $('payload').value.trim(), ...(amount ? {amount: Number(amount)} : {})}, crypto.randomUUID ? crypto.randomUUID() : String(Date.now()) + Math.random());
            say(result(paid));
            if (paid.status === 'COMPLETED') event.target.reset();
        });
    });
    setInterval(() => { if (payer) refresh().catch(() => {}); }, 3000);
})();
