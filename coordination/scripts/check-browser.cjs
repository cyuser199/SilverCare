const assert = require('node:assert/strict');
const { chromium } = require('playwright');

const userUrl = process.env.SILVERCARE_USER_URL || 'http://127.0.0.1:18089';
const coordinationUrl = 'http://127.0.0.1:18090';

async function request(page, path, method = 'GET', body) {
    return page.evaluate(async ({ path, method, body }) => {
        const response = await fetch(path, {
            method,
            headers: { 'Content-Type': 'application/json', 'X-SilverCare': '1' },
            body: body === undefined ? undefined : JSON.stringify(body),
        });
        if (!response.ok) {
            throw new Error(path + ' returned HTTP ' + response.status);
        }
        return response.status === 204 ? null : response.json();
    }, { path, method, body });
}

async function run() {
    const browser = await chromium.connectOverCDP('http://127.0.0.1:9222');
    try {
        const context = await browser.newContext();
        try {
            const user = await context.newPage();
            const coordination = await context.newPage();
            await user.goto(userUrl);
            await coordination.goto(coordinationUrl + '/api/coordination/demo');

            const userApi = (path, method, body) => request(user, '/api/v1/' + path, method, body);
            const coord = (path, method, body) => request(coordination, '/api/coordination/' + path, method, body);
            const { seedDay } = await coord('demo');
            const schedule = () => coord('schedule?day=' + seedDay);
            const preview = (member, time) => coord('preview', 'POST', {
                hospital: '市一医院', department: '眼科', appointment: seedDay + 'T' + time,
                origin: 'CENTRAL', transport: 'BUS', remind: true, accompany: true,
                recipient: member.relation, familyId: member.id,
            });
            const confirm = token => coord('confirm', 'POST', { token });
            const retry = token => coord('notification/retry', 'POST', { token });
            const permission = (member, allowed) => userApi('family/' + member.id + '/permission', 'PUT', {
                allowed, version: member.version,
            });

            await userApi('session', 'POST', { account: 'u_demo_001', password: 'Demo-001!' });
            const family = await userApi('family');
            let daughter = family.find(member => member.relation === '女儿');
            let son = family.find(member => member.relation === '儿子');
            assert.ok(daughter.allowed && !son.allowed, 'Use freshly started demo services');
            assert.equal((await schedule()).length, 1, 'Use freshly started demo services');

            const conflict = await preview(daughter, '09:30');
            assert.equal(conflict.state, 'CONFLICT');
            assert.equal(conflict.alternatives.length, 3);
            assert.equal(conflict.token, null);
            assert.equal((await schedule()).length, 1);

            const valid = await preview(daughter, '11:00');
            const beforeConfirm = await coord('result', 'POST', { token: valid.token });
            assert.equal(beforeConfirm.state, 'REVIEW');
            assert.equal((await schedule()).length, 1);
            const success = await confirm(valid.token);
            assert.equal(success.card.notification, 'SENT');
            assert.equal(success.card.reminders.length, 2);
            assert.equal(success.card.travel.departure.slice(11, 16), '10:15');
            assert.ok(success.card.travel.materials.length > 0);
            assert.deepEqual(await coord('result', 'POST', { token: valid.token }), success);
            assert.deepEqual(await confirm(valid.token), success);

            const reviewed = await preview(daughter, '13:00');
            assert.equal(reviewed.state, 'REVIEW');
            assert.match(reviewed.recipient.maskedContact, /^[0-9]{3}\*{4}[0-9]{4}$/);
            daughter = await permission(daughter, false);
            assert.equal(daughter.allowed, false);
            const blocked = await confirm(reviewed.token);
            assert.equal(blocked.card.notification, 'BLOCKED');
            assert.equal(blocked.card.recipient, null);
            assert.deepEqual(blocked.actions, []);
            assert.equal(blocked.card.reminders.length, 2);
            assert.deepEqual(await retry(reviewed.token), blocked);
            assert.equal((await preview(daughter, '17:00')).state, 'ERROR');

            son = await permission(son, true);
            const retryable = await preview(son, '15:00');
            const first = await confirm(retryable.token);
            assert.equal(first.card.notification, 'FAILED');
            const retried = await retry(retryable.token);
            assert.equal(retried.card.notification, 'SENT');
            assert.deepEqual(retried.card.reminders, first.card.reminders);
            assert.deepEqual(await retry(retryable.token), retried);

            const second = await preview(son, '17:00');
            const secondFailure = await confirm(second.token);
            assert.equal(secondFailure.card.notification, 'FAILED');
            son = await permission(son, false);
            assert.equal(son.allowed, false);
            const blockedRetry = await retry(second.token);
            assert.equal(blockedRetry.card.notification, 'BLOCKED');
            assert.deepEqual(blockedRetry.actions, []);
            assert.deepEqual(blockedRetry.card.reminders, secondFailure.card.reminders);
            assert.deepEqual(await retry(second.token), blockedRetry);

            const agenda = await schedule();
            assert.equal(agenda.length, 5);
            assert.deepEqual(agenda.map(event => event.start).sort(), agenda.map(event => event.start));

            await userApi('session', 'POST', { account: 'u_demo_002', password: 'Demo-002!' });
            assert.equal((await preview(daughter, '19:30')).state, 'ERROR');
            assert.equal((await retry(second.token)).state, 'INVALID');
            console.log('PASS TC-77/78/79/85 (module scope), TC-86/87/88 (user integration)');
            console.log('Authorized send SENT; revoked confirm BLOCKED; failed retry SENT; revoked retry BLOCKED; schedule count 1 -> 5.');
        } finally {
            await context.close();
        }
    } finally {
        await browser.close();
    }
}

run().catch(error => {
    console.error(error.message);
    process.exitCode = 1;
});
