/* Local renderer for StatisticsService. Only the visible page owns nodes and event handlers. */
(() => {
    'use strict';

    const main = document.querySelector('main');
    const nav = document.querySelector('nav');
    const tabs = nav.querySelector('.segments');
    const palette = ['#3979ee', '#15b59c', '#fd9953', '#9369ec', '#e95d86', '#52b9df', '#dbb44d', '#57758d'];
    const decimal = new Intl.NumberFormat('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    let data, privateMode = false, page = 0, income = false, selected = 0;
    let trendIndex = -1, hourIndex = -1, heatIndex = -1;

    function el(tag, cls, text) {
        const node = document.createElement(tag);
        if (cls) node.className = cls;
        if (text != null) node.textContent = text;
        return node;
    }

    function group(cls, ...children) {
        const node = el('div', cls);
        node.append(...children);
        return node;
    }

    function svg(parent, tag, attrs) {
        const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
        for (const [key, value] of Object.entries(attrs)) node.setAttribute(key, value);
        parent.append(node);
        return node;
    }

    function icon(parent, path) {
        const node = svg(parent, 'svg', { viewBox: '0 0 24 24', 'aria-hidden': true, fill: 'none' });
        svg(node, 'path', { d: path, stroke: 'currentColor', 'stroke-width': 2,
            'stroke-linecap': 'round', 'stroke-linejoin': 'round' });
    }

    function card(title, action) {
        const section = el('section');
        const header = el('header');
        header.append(el('h2', '', title));
        if (action) header.append(action);
        section.append(header);
        return section;
    }

    function notice(title, subtitle) {
        const box = group('notice');
        box.setAttribute('role', 'status');
        icon(box, 'M4 20V11M12 20V4M20 20V8');
        box.append(el('strong', '', title), el('span', '', subtitle));
        return box;
    }

    const num = value => Number.isFinite(Number(value)) ? Number(value) : 0;
    const ratio = (value, total) => total > 0 ? value / total * 100 : 0;
    const pct = value => num(value).toFixed(1).replace(/\.0$/, '') + '%';
    const shareLabel = share => {
        if (share > 0 && share < .05) return '<0.1%';
        if (share > 99.95 && share < 100) return '>99.9%';
        return pct(share);
    };
    const count = n => num(n) + ' 笔';
    const mask = '••••';
    const number = value => decimal.format(Math.abs(num(value)) < .005 ? 0 : num(value));
    const money = value => privateMode ? mask : (value <= -.005 ? '−¥' : '¥') + number(Math.abs(value));
    const hue = index => palette[index % palette.length];
    const category = row => row.category || '未分类';
    const sum = rows => rows.reduce((total, row) => total + num(row.amount), 0);

    function amount(node, value, cents = false) {
        if (privateMode) {
            node.textContent = mask;
            return;
        }
        const text = number(Math.abs(value));
        node.classList.toggle('large', text.length > (cents ? 12 : 9));
        node.append(el('span', 'currency', value <= -.005 ? '−¥' : '¥'));
        if (cents) node.append(text.slice(0, -3), el('span', 'cents', text.slice(-3)));
        else node.append(text);
    }

    function dot(color) {
        const bullet = el('i', 'dot');
        bullet.style.setProperty('--color', color);
        return bullet;
    }

    function bar(value, color) {
        const fill = el('div', 'fill');
        fill.style.width = Math.min(100, Math.max(0, value)) + '%';
        if (color) fill.style.setProperty('--color', color);
        return group('track', fill);
    }

    function segments(control, index, change) {
        control.style.setProperty('--pos', index * 100 + '%');
        Array.from(control.children).forEach((button, i) => {
            button.setAttribute('aria-pressed', String(i === index));
            button.onclick = () => { if (index !== i) change(i); };
        });
    }

    function comparison(now, last) {
        if (privateMode) return mask;
        if (!last) return now ? '上期为零' : '与上期持平';
        const diff = ((now - last) / Math.abs(last)) * 100;
        if (Math.abs(diff) < .05) return '与上期持平';
        return '较上期 ' + (diff > 0 ? '+' : '') + pct(diff);
    }

    function balance() {
        const hero = document.querySelector('#balance').content.firstElementChild.cloneNode(true);
        const stats = data.basicStats;
        const prev = data.historicalData.lastPeriod;
        const rate = stats.totalIncome > 0 ? '结余率 ' + pct(stats.savingsRate) : '本期无收入';
        hero.querySelector('.rate').textContent = privateMode ? '金额已隐藏' : rate;
        amount(hero.querySelector('.balance'), data.overview.netIncome, true);
        const pair = hero.querySelector('.pair');
        if (!privateMode && [stats.totalIncome, stats.totalExpense].some(value => number(value).length > 11)) {
            pair.classList.add('wide');
        }
        for (const isIncome of [true, false]) {
            const key = isIncome ? 'totalIncome' : 'totalExpense';
            const label = group('label');
            icon(label, isIncome ? 'M5 19 19 5M6 5h13v13' : 'M19 5 5 19M18 19H5V6');
            label.append(isIncome ? '收入' : '支出');
            const value = el('strong');
            amount(value, stats[key]);
            pair.append(group('', label, value,
                el('small', '', comparison(stats[key], prev[key]))));
        }
        return hero;
    }

    // Horizontal scrubbing leaves vertical scrolling and Android's pull-to-refresh available.
    function slider(node, label, size, start, select) {
        node.tabIndex = 0;
        node.setAttribute('role', 'slider');
        node.setAttribute('aria-label', label);
        node.setAttribute('aria-valuemin', '1');
        node.setAttribute('aria-valuemax', String(size));
        let lastIndex = -1;
        function update(index) {
            index = Math.max(0, Math.min(size - 1, index));
            if (index === lastIndex) return;
            lastIndex = index;
            node.setAttribute('aria-valuenow', String(index + 1));
            node.setAttribute('aria-valuetext', select(index));
        }
        let downX = 0;
        function move(event) {
            const box = node.getBoundingClientRect();
            update(Math.round((event.clientX - box.left) / box.width * (size - 1)));
        }
        node.onpointerdown = event => {
            downX = event.clientX;
            node.setPointerCapture(event.pointerId);
        };
        node.onpointermove = event => {
            if (node.hasPointerCapture(event.pointerId) && Math.abs(event.clientX - downX) >= 4) move(event);
        };
        node.onpointerup = event => { if (node.hasPointerCapture(event.pointerId)) move(event); };
        node.onkeydown = event => {
            const keys = { ArrowLeft: lastIndex - 1, ArrowRight: lastIndex + 1, Home: 0, End: size - 1 };
            if (keys[event.key] == null) return;
            event.preventDefault();
            update(keys[event.key]);
        };
        update(start);
    }

    function ticks(labels, max) {
        const axis = group('ticks');
        const length = Math.min(labels.length, max);
        for (let i = 0; i < length; i++) {
            const index = length > 1 ? Math.round((labels.length - 1) * i / (length - 1)) : 0;
            const tick = el('span', '', labels[index]);
            tick.style.left = (length > 1 ? index / (labels.length - 1) * 100 : 50) + '%';
            axis.append(tick);
        }
        return axis;
    }

    function dateLabel(raw) {
        const parts = raw.split('-').map(Number);
        if (parts.length === 3) return parts[1] + '/' + parts[2];
        if (parts.length === 2) return parts[1] + '月';
        return parts[0] + '年';
    }

    function scaleLabel(value) {
        if (privateMode) return '';
        const unit = Math.abs(value) >= 100000000 ? 100000000 : Math.abs(value) >= 10000 ? 10000 : 1;
        return Number((value / unit).toFixed(2)) + (unit === 1 ? '' : unit === 10000 ? '万' : '亿');
    }

    function stepSize(range) {
        const unit = Math.pow(10, Math.floor(Math.log10(Math.max(.01, range))));
        return [1, 2, 2.5, 5, 10].find(n => unit * n >= range) * unit;
    }

    function trend(hidden = -1) {
        const { labels, incomes, expenses } = data.trend;
        const legend = group('legend');
        const section = card('收支趋势', legend);
        if (!labels.length) return section;
        const detail = group('row chart-detail');
        const axis = group('y-axis');
        const graph = group('graph');
        const plot = group('plot', axis, graph);
        const ticksAt = labels.map(dateLabel);
        if (labels[0].length === 7) {
            labels.forEach((label, i) => {
                if (!i || label.endsWith('-01')) ticksAt[i] = label.slice(2, 4) + '.' + label.slice(-2);
            });
        }
        plot.append(el('div'), ticks(ticksAt, 4));
        section.append(detail, plot);
        const series = [
            { title: '收入', color: 'var(--income)', values: incomes },
            { title: '支出', color: 'var(--expense)', values: expenses }
        ];
        const chart = svg(graph, 'svg', { viewBox: '0 0 300 148', preserveAspectRatio: 'none', 'aria-hidden': true });
        const x = i => labels.length < 2 ? 150 : 300 * i / (labels.length - 1);
        let min = 0, max = 0;
        const visible = series.filter((item, i) => i !== hidden);
        for (const { values } of visible) {
            for (const v of values) { min = Math.min(min, v); max = Math.max(max, v); }
        }
        const step = stepSize((max - min || 3) / 3);
        const low = Math.floor(min / step) * step;
        const high = Math.ceil(max / step) * step || (min ? 0 : 3);
        const y = value => 148 * (high - value) / (high - low);
        const steps = Math.round((high - low) / step);
        let longest = '';
        for (let i = 0; i <= steps; i++) {
            const v = low + i * step;
            const label = scaleLabel(v);
            if (label.length > longest.length) longest = label;
            const tick = el('span', '', label);
            tick.style.top = y(v) / 148 * 100 + '%';
            axis.append(tick);
            svg(chart, 'line', { x1: 0, x2: 300, y1: y(v), y2: y(v), stroke: 'var(--line)',
                'stroke-dasharray': Math.abs(v) < .00001 ? 'none' : '3 3' });
        }
        axis.append(el('span', 'measure', longest));
        const defs = svg(chart, 'defs', {});
        const cursor = svg(chart, 'line', { y1: 0, y2: 148, stroke: 'var(--secondary)', opacity: .45, 'stroke-dasharray': '3 4' });
        const date = el('span');
        detail.append(date);
        series.forEach(({ title, color, values }, i) => {
            const key = el('button');
            key.append(dot(color), title);
            legend.append(key);
            key.setAttribute('aria-pressed', String(i !== hidden));
            key.onclick = () => {
                // A single deposit can flatten the expense line. Recompute the scale in this card only.
                const focused = document.activeElement === key;
                const next = trend(hidden < 0 ? i : -1);
                section.replaceWith(next);
                if (focused) next.querySelectorAll('.legend button')[i].focus({ preventScroll: true });
            };
            if (i === hidden) return;
            const id = 'series' + i;
            const shade = svg(defs, 'linearGradient', { id, x1: 0, x2: 0, y1: 0, y2: 1 });
            svg(shade, 'stop', { offset: 0, 'stop-color': color, 'stop-opacity': .19 });
            svg(shade, 'stop', { offset: 1, 'stop-color': color, 'stop-opacity': .01 });
            const layer = svg(chart, 'g', {});
            let d = 'M' + x(0) + ',' + y(values[0]);
            for (let j = 1; j < values.length; j++) {
                const blend = (x(j) - x(j - 1)) * .24;
                d += 'C' + (x(j - 1) + blend) + ',' + y(values[j - 1]) +
                    ' ' + (x(j) - blend) + ',' + y(values[j]) + ' ' + x(j) + ',' + y(values[j]);
            }
            if (values.length > 1) svg(layer, 'path', { d: d + 'L300,' + y(0) + 'H0Z', fill: 'url(#' + id + ')' });
            svg(layer, 'path', { d, fill: 'none', stroke: color, 'stroke-width': 2.3, 'stroke-linejoin': 'round' });
            const marker = svg(layer, 'circle', { r: 4.2, fill: color, stroke: 'var(--surface)', 'stroke-width': 2 });
            const value = el('strong');
            detail.append(group('', dot(color), value));
            Object.assign(series[i], { marker, value });
        });
        slider(graph, '收支趋势', labels.length, trendIndex < 0 ? labels.length - 1 : trendIndex, index => {
            trendIndex = index;
            date.textContent = labels[index].length === 7 ? labels[index] : dateLabel(labels[index]);
            cursor.setAttribute('x1', x(index));
            cursor.setAttribute('x2', x(index));
            visible.forEach(({ marker, value, values }) => {
                marker.setAttribute('cx', x(index));
                marker.setAttribute('cy', y(values[index]));
                value.textContent = money(values[index]);
            });
            return [labels[index], ...visible.map(item => item.title + ' ' + item.value.textContent)].join('，');
        });
        return section;
    }

    function ranking(rows, total, pick, preview = false) {
        const list = group('rank');
        rows.forEach((row, i) => {
            const item = el('button');
            item.onclick = () => pick(i);
            const share = ratio(row.amount, total);
            const label = group('name', dot(hue(i)), el('span', '', category(row)));
            item.append(label, el('strong', '', money(row.amount)), bar(share, hue(i)), el('span', 'muted', shareLabel(share)));
            if (!preview) {
                const detail = el('small', '', count(row.count) + ' · 日均 ' + money(row.avgPerDay));
                detail.hidden = true;
                item.append(detail);
            }
            list.append(item);
        });
        return list;
    }

    function daily() {
        const { overview, dailyStats: d, basicStats: b } = data;
        const section = card('日均收支', el('small', '', data.periodDays + ' 天 · ' + count(overview.totalTransactions)));
        const table = group('table');
        if (!privateMode && [b.avgIncomePerDay, b.avgExpensePerDay].some(v => number(v * 30).length > 8)) {
            table.classList.add('wide');
        }
        const measures = [
            ['', '收入', '支出'],
            ['日均金额', money(b.avgIncomePerDay), money(b.avgExpensePerDay)],
            ['30 天估算', money(b.avgIncomePerDay * 30), money(b.avgExpensePerDay * 30)],
            ['日均笔数', d.dailyIncomeFreq.toFixed(2), d.dailyExpenseFreq.toFixed(2)],
            ['总笔数', count(d.totalIncomeCount), count(d.totalExpenseCount)]
        ];
        measures.forEach((row, i) => row.forEach((text, j) => {
            table.append(el(i && j ? 'strong' : 'span', '', text));
        }));
        section.append(table, el('p', 'foot divider', '全部交易日均 ' + overview.dailyTransactions.toFixed(1) + ' 笔，含转账等记录。'));
        return section;
    }

    function overview() {
        const hero = balance();
        if (!data.expenseByCategory.length && data.basicStats.totalExpense < 0) {
            hero.append(el('p', 'hero-note', '本期收到的退款已从支出中扣除。'));
        }
        const blocks = [hero, trend()];
        const useIncome = !data.expenseByCategory.length;
        const rows = useIncome ? data.incomeByCategory : data.expenseByCategory;
        if (rows.length) {
            const link = el('button', 'link', '查看全部');
            icon(link, 'M8 5l7 7-7 7');
            const open = index => {
                income = useIncome;
                selected = index;
                navigate(1);
            };
            link.onclick = () => open(0);
            const section = card(useIncome ? '主要收入' : '主要支出', link);
            const total = sum(rows);
            section.append(ranking(rows.slice(0, 3), total, open, true));
            if (!useIncome && hasRefunds(total)) section.append(refundNote(total));
            blocks.push(section);
        }
        blocks.push(daily());
        return blocks;
    }

    const hasRefunds = gross => Math.abs(gross - data.basicStats.totalExpense) >= .005;
    const refundNote = gross => el('p', 'foot divider', '分类按退款前支出统计。概览已扣除退款 '
        + money(gross - data.basicStats.totalExpense) + '。');

    function breakdown() {
        const picker = group('segments picker', el('button', '', '支出'), el('button', '', '收入'));
        segments(picker, Number(income), index => window.switchCategoryTab(index ? 'income' : 'expense'));
        const section = card('分类占比', picker);
        const rows = income ? data.incomeByCategory : data.expenseByCategory;
        if (!rows.length) {
            section.append(notice('本期暂无' + (income ? '收入' : '支出'), '可切换收支类型或更改日期范围'));
            return [section];
        }
        const total = sum(rows);
        const ring = group('ring');
        const graph = svg(ring, 'svg', { viewBox: '0 0 128 128', 'aria-hidden': true });
        const base = { cx: 64, cy: 64, r: 52, fill: 'none', 'stroke-width': 15 };
        svg(graph, 'circle', { ...base, stroke: 'var(--line)' });
        const percent = el('strong');
        ring.append(group('ring-label', percent, el('small', '', income ? '收入占比' : '支出占比')));
        const description = group('ring-copy');
        const list = ranking(rows, total, select);
        const slices = [];
        let offset = 0;
        rows.forEach((row, i) => {
            const part = ratio(row.amount, total);
            const gap = part < 100 ? Math.min(.64, part / 4) : 0;
            const segment = svg(graph, 'circle', { ...base, stroke: hue(i), pathLength: 100,
                'stroke-dasharray': (part - gap) + ' 100', 'stroke-dashoffset': -offset - gap / 2 });
            segment.onclick = () => select(i);
            slices.push(segment);
            offset += part;
        });
        function select(index) {
            selected = index;
            const active = rows[index];
            percent.textContent = shareLabel(ratio(active.amount, total));
            description.replaceChildren(
                group('name', dot(hue(index)), el('span', '', category(active))),
                el('strong', '', money(active.amount)), el('small', '', count(active.count)),
                el('small', '', '笔均 ' + money(active.count ? active.amount / active.count : 0))
            );
            slices.forEach((slice, i) => {
                slice.setAttribute('stroke-width', i === index ? 20 : 14);
                slice.setAttribute('opacity', i === index ? 1 : .83);
                const item = list.children[i];
                item.setAttribute('aria-pressed', String(i === index));
                item.lastElementChild.hidden = i !== index;
            });
        }
        select(Math.min(selected, rows.length - 1));
        const wide = !privateMode && number(total).length > 11;
        section.append(group(wide ? 'ring-wrap wide' : 'ring-wrap', ring, description));
        section.append(group('row divider', el('small', '', rows.length + ' 个分类'),
            el('strong', '', '合计 ' + money(total))), list);
        if (!income && hasRefunds(total)) section.append(refundNote(total));
        const blocks = [section];
        if (!income && data.scatter.points.length) blocks.push(scatter());
        if (!income && data.wordCloud.words.length) {
            const keywords = card('消费热词', el('small', '', '字号随支出变化'));
            const cloud = group('cloud');
            const max = Math.max(1, ...data.wordCloud.words.map(word => word.value));
            data.wordCloud.words.forEach((word, i) => {
                const button = el('button', '', word.name || '未分类');
                button.style.fontSize = (.82 + .88 * Math.sqrt(Math.max(0, word.value) / max)) + 'rem';
                button.onclick = () => {
                    select(i);
                    window.scrollTo(0, 0);
                };
                cloud.append(button);
            });
            keywords.append(cloud);
            blocks.push(keywords);
        }
        return blocks;
    }

    function scatter() {
        const { points, medianAvg, medianFreq } = data.scatter;
        const section = card('消费象限', el('small', '', '虚线为中位数'));
        const grid = group('bubbles');
        const detail = group('row chart-detail');
        const maxX = Math.max(1, ...points.map(p => p.freq));
        const maxY = Math.max(1, ...points.map(p => p.avgPrice));
        const x = n => 5 + n / maxX * 89 + '%';
        const y = n => 8 + n / maxY * 84 + '%';
        grid.style.setProperty('--mx', x(medianFreq));
        grid.style.setProperty('--my', y(medianAvg));
        const describe = p => count(p.freq) + ' · 笔均 ' + money(p.avgPrice);
        function select(index) {
            const point = points[index];
            detail.replaceChildren(el('strong', '', point.name || '未分类'), el('span', '', describe(point)));
            Array.from(grid.children).forEach((b, i) => b.setAttribute('aria-pressed', String(i === index)));
        }
        points.forEach((point, i) => {
            const node = el('button');
            node.style.left = x(point.freq);
            node.style.bottom = y(point.avgPrice);
            node.style.setProperty('--size', Math.min(point.size + 4, 26) + 'px');
            node.style.setProperty('--color', hue(i));
            node.setAttribute('aria-label', (point.name || '未分类') + ' ' + describe(point));
            node.onclick = () => select(i);
            grid.append(node);
        });
        select(0);
        section.append(detail, grid, group('row foot', el('span', '', '纵轴 · 笔均金额'), el('span', '', '横轴 · 消费笔数')));
        return section;
    }

    function hours() {
        const { amounts, counts, hours } = data.hourStats;
        const peak = amounts.indexOf(Math.max(...amounts));
        const section = card('支出时段', el('small', '', '按小时汇总'));
        const detail = group('row chart-detail');
        const graph = group('');
        graph.id = 'hourChart';
        amounts.forEach(value => {
            const bar = el('i', value ? '' : 'zero');
            bar.style.height = ratio(value, amounts[peak]) + '%';
            graph.append(bar);
        });
        slider(graph, '各时段支出', hours.length, hourIndex < 0 ? peak : hourIndex, i => {
            hourIndex = i;
            const text = hours[i] + ':00 – ' + hours[i] + ':59';
            Array.from(graph.children).forEach((node, index) => node.classList.toggle('active', index === i));
            detail.replaceChildren(el('span', '', text), el('strong', '', count(counts[i]) + ' · ' + money(amounts[i])));
            return detail.textContent;
        });
        const night = privateMode ? mask : pct(data.timeInsight.nightRatio);
        const axis = ticks(['00', '06', '12', '18', '23'], 5);
        Array.from(axis.children).forEach((tick, i) => {
            if (i > 0 && i < 4) tick.style.left = ((6 * i + .5) / 24 * 100) + '%';
        });
        section.append(detail, graph, axis,
            el('p', 'foot divider', hours[peak] + ' 时的支出最多，夜间（22 时至次日 6 时）占 ' + night + '。'));
        return section;
    }

    function heatmap() {
        const { values, maxValue, weekDays, hours } = data.heatmap;
        const section = card('一周分布', group('row foot', '少', el('i', 'scale'), '多'));
        const grid = group('heat');
        const detail = group('row chart-detail');
        grid.append(el('span'));
        hours.forEach((hour, i) => grid.append(el('small', '', i % 2 ? '' : hour.slice(0, 2))));
        const cells = Array.from({ length: 7 }, () => Array(12).fill(0));
        values.forEach(([hour, day, value]) => { cells[day][hour] = value; });
        const buttons = [];
        function select(index, time, value) {
            heatIndex = index;
            buttons.forEach((btn, i) => btn.setAttribute('aria-pressed', String(i === index)));
            detail.replaceChildren(el('span', '', time), el('strong', '', money(value)));
        }
        for (const day of [1, 2, 3, 4, 5, 6, 0]) {
            grid.append(el('small', '', weekDays[day]));
            cells[day].forEach((value, hour) => {
                const index = buttons.length;
                const label = weekDays[day] + ' ' + hours[hour] + ' – ' + (hours[hour + 1] || '24:00');
                const cell = el('button');
                cell.setAttribute('aria-label', label + ' ' + money(value));
                cell.style.setProperty('--amount', value && maxValue ? .12 + .88 * Math.sqrt(value / maxValue) : 0);
                cell.onclick = () => select(index, label, value);
                buttons.push(cell);
                grid.append(cell);
                if (heatIndex < 0 && value === maxValue) heatIndex = index;
            });
        }
        buttons[Math.max(0, heatIndex)].click();
        section.append(detail, grid);
        return section;
    }

    function distribution() {
        const { labels, counts } = data.amountDistribution;
        const section = card('单笔支出分布', el('small', '', '单位 · 元'));
        const max = Math.max(...counts);
        labels.forEach((label, i) => {
            const bucket = privateMode ? '第 ' + (i + 1) + ' 档' : label.replace('-', ' – ');
            section.append(group('bar-row', el('span', '', bucket), bar(ratio(counts[i], max)), el('strong', '', count(counts[i]))));
        });
        return section;
    }

    function insights() {
        const { latteFactor, largeExpense, weekend, tags, profile } = data.insights;
        const total = sum(data.expenseByCategory);
        const section = card('消费特点');
        const facts = group('facts');
        function fact(title, subtitle, value) {
            facts.append(group('row', group('name-copy', title, el('small', '', subtitle)), el('strong', '', value)));
        }
        if (!privateMode) {
            const badges = group('tags');
            [profile.text, data.timeInsight.patternText, ...tags.map(item => item.text)].forEach(tag => {
                if (tag) badges.append(el('span', '', tag));
            });
            section.append(badges);
        }
        fact('支出最多', count(data.expenseByCategory[0].count), category(data.expenseByCategory[0]));
        fact('小额支出', count(latteFactor.count) + (privateMode ? '' : ' · 单笔低于 100 元'), money(latteFactor.amount));
        fact('大额支出', count(largeExpense.count) + (privateMode ? '' : ' · 单笔至少 1,000 元'), money(largeExpense.amount));
        fact('周末支出', privateMode ? '周六和周日' : '占 ' + pct(ratio(weekend.amount, total)), money(weekend.amount));
        section.append(facts);
        if (hasRefunds(total)) section.append(refundNote(total));
        return section;
    }

    function habits() {
        if (!data.expenseByCategory.length) return [notice('本期暂无支出', '可更改日期范围，查看其他时段的记录')];
        return [hours(), heatmap(), distribution(), insights()];
    }

    function render() {
        if (!data) return;
        segments(tabs, page, navigate);
        const hasData = data.overview.totalTransactions || data.expenseByCategory.length || data.incomeByCategory.length;
        nav.hidden = !hasData;
        const content = hasData ? [overview, breakdown, habits][page]() :
            [notice('这段时间还没有账单', '点右上角日历，查看其他日期')];
        main.replaceChildren(...content);
        main.setAttribute('aria-busy', 'false');
    }

    function navigate(index) {
        page = index;
        render();
        window.scrollTo(0, 0);
    }

    window.switchCategoryTab = type => {
        income = type === 'income';
        selected = 0;
        navigate(1);
    };
    window.togglePrivacyMode = hidden => {
        privateMode = Boolean(hidden);
        render();
    };
    window.setThemeColors = (incomeColor, expenseColor) => {
        const root = document.documentElement;
        root.classList.toggle('dark', Boolean(window.__isDarkMode));
        root.style.setProperty('--income', incomeColor);
        root.style.setProperty('--expense', expenseColor);
    };
    window.showError = () => {
        data = null;
        nav.hidden = true;
        main.setAttribute('aria-busy', 'false');
        main.replaceChildren(notice('暂时无法读取统计', '下拉刷新，或切换日期后重试'));
    };
    window.beginPeriod = () => {
        data = null;
        nav.hidden = true;
        main.setAttribute('aria-busy', 'true');
        main.replaceChildren(el('div', 'notice', '正在读取收支记录…'));
    };
    window.setJson = (summary, hidden = privateMode) => {
        privateMode = Boolean(hidden);
        const initial = !data;
        data = summary;
        selected = 0;
        trendIndex = hourIndex = heatIndex = -1;
        try {
            if (!data) return window.showError();
            if (initial) income = !data.expenseByCategory.length && !!data.incomeByCategory.length;
            render();
        } catch {
            window.showError();
        }
    };
})();
