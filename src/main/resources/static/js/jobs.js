function plainLeftClick(event) {
    return event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey;
}

function showEnd(link, focus) {
    const newest = new URL(link.href);
    newest.searchParams.delete('after');
    const end = document.createElement('p');
    end.id = 'end-of-results';
    end.tabIndex = -1;
    end.append("You've reached the end of the results. ");
    const back = document.createElement('a');
    back.href = newest.pathname + newest.search;
    back.textContent = 'Back to the newest jobs';
    end.append(back);
    link.replaceWith(end);
    if (focus) {
        end.focus();
    }
}

async function loadMore(link) {
    link.setAttribute('aria-busy', 'true');
    link.textContent = 'Loading…';
    try {
        const response = await fetch(link.href, {headers: {Accept: 'text/html'}});
        if (!response.ok) {
            throw new Error('HTTP ' + response.status);
        }
        const next = new DOMParser().parseFromString(await response.text(), 'text/html');
        const body = document.querySelector('#jobs tbody');
        const loaded = new Set([...body.rows].map(row => row.dataset.jobId));
        const rows = [...next.querySelectorAll('#jobs tbody tr')].filter(row => !loaded.has(row.dataset.jobId));
        body.append(...rows);

        const total = next.getElementById('matching-count');
        const count = document.getElementById('matching-count');
        if (total && count) {
            count.textContent = total.textContent;
        }
        const shown = document.getElementById('loaded');
        if (shown) {
            shown.textContent = body.rows.length;
        }

        const more = next.getElementById('load-more');
        if (more) {
            link.href = more.getAttribute('href');
            link.textContent = 'Load more';
            link.removeAttribute('aria-busy');
        } else {
            showEnd(link, rows.length === 0);
        }
        rows[0]?.querySelector('a')?.focus();
    } catch (error) {
        window.location.assign(link.href);
    }
}

function removeTrackedRow(row) {
    const next = row.nextElementSibling ?? row.previousElementSibling;
    row.remove();
    const count = document.getElementById('matching-count');
    if (count) {
        const total = Math.max(0, parseInt(count.textContent.replace(/[^0-9]/g, ''), 10) - 1);
        count.textContent = total === 1 ? '1 matching job' : total.toLocaleString('en-US') + ' matching jobs';
    }
    const body = document.querySelector('#jobs tbody');
    const loaded = document.getElementById('loaded');
    if (loaded) {
        loaded.textContent = body.rows.length;
    }
    const status = document.getElementById('track-status') ?? document.createElement('p');
    status.id = 'track-status';
    status.setAttribute('role', 'status');
    status.tabIndex = -1;
    status.textContent = body.rows.length === 0
        ? 'Tracked. No more jobs to show here.'
        : 'Tracked, and hidden from this list.';
    if (!status.isConnected) {
        document.getElementById('jobs').before(status);
    }
    const target = next?.querySelector('a') ?? document.getElementById('load-more') ?? status;
    target.focus();
}

async function track(form) {
    const button = form.querySelector('button');
    button.disabled = true;
    button.textContent = 'Tracking…';
    try {
        const response = await fetch(form.action, {
            method: 'POST',
            headers: {Accept: 'application/json'},
            body: new URLSearchParams(new FormData(form))
        });
        if (!response.ok || !response.headers.get('Content-Type')?.includes('application/json')) {
            throw new Error('HTTP ' + response.status);
        }
        const tracked = await response.json();
        if (document.getElementById('jobs')?.dataset.hideTracked === 'true') {
            removeTrackedRow(form.closest('tr'));
            return;
        }
        const link = document.createElement('a');
        link.href = tracked.url;
        link.textContent = 'Tracked';
        form.replaceWith(link);
        link.focus();
    } catch (error) {
        form.submit();
    }
}

document.addEventListener('click', (event) => {
    const link = event.target.closest('#load-more');
    if (!link || !plainLeftClick(event)) {
        return;
    }
    event.preventDefault();
    if (link.getAttribute('aria-busy') !== 'true') {
        loadMore(link);
    }
});

document.addEventListener('submit', (event) => {
    const form = event.target.closest('form[data-track]');
    if (!form) {
        return;
    }
    event.preventDefault();
    if (!form.querySelector('button').disabled) {
        track(form);
    }
});

const filterPanel = document.querySelector('.filter-panel');
if (filterPanel) {
    const narrow = window.matchMedia('(max-width: 40rem)');
    let openOnPhone = false;
    filterPanel.addEventListener('toggle', () => {
        if (narrow.matches) {
            openOnPhone = filterPanel.open;
        }
    });
    const fit = () => { filterPanel.open = narrow.matches ? openOnPhone : true; };
    fit();
    narrow.addEventListener('change', fit);
}
