import 'dart:convert';
import 'dart:io';
import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'package:shared_preferences/shared_preferences.dart';
import 'package:flutter_local_notifications/flutter_local_notifications.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final notifier = ProxyNotifier();
  await notifier.init();
  runApp(ProxyApp(notifier: notifier));
}

class ProxyNotifier {
  final FlutterLocalNotificationsPlugin _plugin = FlutterLocalNotificationsPlugin();
  Future<void> init() async {
    const initAndroid = AndroidInitializationSettings('@mipmap/ic_launcher');
    const init = InitializationSettings(android: initAndroid);
    await _plugin.initialize(init);
    try {
      final a = _plugin.resolvePlatformSpecificImplementation<AndroidFlutterLocalNotificationsPlugin>();
      await a?.requestNotificationsPermission();
    } catch (_) {}
  }
  Future<void> showWorking(String proxy, double ms) async {
    const android = AndroidNotificationDetails(
      'proxy_working', 'بروكسي شغال',
      importance: Importance.high, priority: Priority.high,
    );
    await _plugin.show(proxy.hashCode, '✅ بروكسي شغال', '$proxy • ${ms.toStringAsFixed(0)}ms', NotificationDetails(android: android));
  }
  Future<void> showNewSources(int count) async {
    const android = AndroidNotificationDetails(
      'proxy_sources', 'تحديث البروكسيات',
      importance: Importance.low, priority: Priority.low,
    );
    await _plugin.show(999, '🔄 تم تحديث القائمة', 'تم جلب $count بروكسي جديد', NotificationDetails(android: android));
  }
}

class ProxyItem {
  final String ip, port, protocol, country, countryCode;
  double latency;
  ProxyItem({required this.ip, required this.port, required this.protocol, this.country = '', this.countryCode = '', this.latency = 0});
  String get address => '$ip:$port';
  String get flag {
    if (countryCode.length != 2) return '🌐';
    return String.fromCharCodes(countryCode.toUpperCase().codeUnits.map((c) => c + 127397));
  }
  Map<String, dynamic> toJson() => {'ip': ip, 'port': port, 'protocol': protocol, 'country': country, 'countryCode': countryCode, 'latency': latency};
  factory ProxyItem.fromJson(Map<String, dynamic> j) => ProxyItem(
    ip: j['ip'] ?? '', port: j['port'] ?? '', protocol: j['protocol'] ?? 'http',
    country: j['country'] ?? '', countryCode: j['countryCode'] ?? '',
    latency: (j['latency'] ?? 0).toDouble(),
  );
}

// 50 مصدر للبروكسيات
const List<String> sources = [
  'https://cdn.jsdelivr.net/gh/proxyscrape/free-proxy-list@main/proxies/all/data.json',
  'https://raw.githubusercontent.com/stormsia/proxy-list/main/data/proxies.json',
  'https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt',
  'https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks4.txt',
  'https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/clarketm/proxy-list/master/proxy-list-raw.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/http.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/socks4.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/socks5.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/http.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks4.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks5.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/HTTPS_RAW.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/SOCKS4_RAW.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/SOCKS5_RAW.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/http.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/zevtyardt/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/zevtyardt/proxy-list/main/socks4.txt',
  'https://raw.githubusercontent.com/zevtyardt/proxy-list/main/socks5.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/http.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/https.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/socks4.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/socks5.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/socks4.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/socks5.txt',
  'https://raw.githubusercontent.com/sunny9577/proxy-scraper/master/proxies.txt',
  'https://raw.githubusercontent.com/hookzof/socks5_list/master/proxy.txt',
  'https://raw.githubusercontent.com/BlackSnowDot/proxylist/main/http.txt',
  'https://raw.githubusercontent.com/BlackSnowDot/proxylist/main/socks4.txt',
  'https://raw.githubusercontent.com/BlackSnowDot/proxylist/main/socks5.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/http.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/socks4.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/socks5.txt',
  'https://raw.githubusercontent.com/elliottophellia/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/elliottophellia/proxy-list/main/socks4.txt',
  'https://raw.githubusercontent.com/elliottophellia/proxy-list/main/socks5.txt',
  'https://raw.githubusercontent.com/MuRongPIG/Proxy-Master/main/http.txt',
  'https://raw.githubusercontent.com/MuRongPIG/Proxy-Master/main/socks4.txt',
  'https://raw.githubusercontent.com/MuRongPIG/Proxy-Master/main/socks5.txt',
  'https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/http.txt',
  'https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/socks4.txt',
  'https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/socks5.txt',
  'https://raw.githubusercontent.com/proxy4parsing/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/proxy4parsing/proxy-list/main/socks4.txt',
];

class ProxyApp extends StatefulWidget {
  final ProxyNotifier notifier;
  const ProxyApp({super.key, required this.notifier});
  @override
  State<ProxyApp> createState() => _ProxyAppState();
}

class _ProxyAppState extends State<ProxyApp> {
  List<ProxyItem> _all = [], _displayed = [], _working = [];
  bool _loading = false;
  String _filter = 'all', _checking = '';
  int _currentPage = 1;
  static const int _itemsPerPage = 1000;
  int _totalPages = 1;
  String _testUrl = 'https://httpbin.org/ip';

  @override
  void initState() {
    super.initState();
    _loadSaved();
    _fetch();
  }

  Future<void> _loadSaved() async {
    final prefs = await SharedPreferences.getInstance();
    _working = (prefs.getStringList('working') ?? []).map((e) => ProxyItem.fromJson(jsonDecode(e))).toList();
    _all = (prefs.getStringList('allProxies') ?? []).map((e) => ProxyItem.fromJson(jsonDecode(e))).toList();
    if (_all.isNotEmpty) { _apply(); }
    setState(() {});
  }

  Future<void> _saveWorking() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setStringList('working', _working.map((p) => jsonEncode(p.toJson())).toList());
  }

  Future<void> _fetch() async {
    setState(() => _loading = true);
    final list = <ProxyItem>[];
    final seen = <String>{};
    for (final url in sources) {
      try {
        final res = await http.get(Uri.parse(url)).timeout(const Duration(seconds: 15));
        if (res.statusCode == 200) {
          if (url.endsWith('.json')) {
            final data = jsonDecode(res.body);
            if (data is List) {
              for (final e in data) {
                if (e is Map) {
                  final ip = e['ip']?.toString() ?? e['proxy']?.toString() ?? '';
                  final port = e['port']?.toString() ?? '';
                  if (ip.isNotEmpty && port.isNotEmpty && seen.add('$ip:$port')) {
                    list.add(ProxyItem(ip: ip, port: port, protocol: e['protocol']?.toString() ?? 'http', country: e['country']?.toString() ?? '', countryCode: e['country_code']?.toString() ?? '', latency: (e['latency_ms'] ?? 0).toDouble()));
                  }
                }
              }
            }
          } else {
            final lines = res.body.split('\n');
            for (final line in lines) {
              final clean = line.trim();
              if (clean.contains(':') && !clean.contains('#')) {
                if (seen.add(clean)) {
                  final parts = clean.split(':');
                  final proto = url.contains('socks5') ? 'socks5' : (url.contains('socks4') ? 'socks4' : 'http');
                  list.add(ProxyItem(ip: parts[0], port: parts[1], protocol: proto));
                }
              }
            }
          }
        }
      } catch (_) {}
    }
    _all = list;
    final prefs = await SharedPreferences.getInstance();
    await prefs.setStringList('allProxies', _all.map((p) => jsonEncode(p.toJson())).toList());
    _apply();
    setState(() => _loading = false);
    widget.notifier.showNewSources(_all.length);
  }

  void _apply() {
    var src = _all;
    if (_filter == 'eg') src = src.where((p) => p.countryCode.toUpperCase() == 'EG').toList();
    else if (_filter == 'arab') {
      const arab = {'EG','SA','AE','KW','QA','BH','OM','JO','LB','IQ','SY','YE','SD','LY','TN','DZ','MA','MR','SO','DJ','KM','PS'};
      src = src.where((p) => arab.contains(p.countryCode.toUpperCase())).toList();
    }
    _totalPages = (src.length / _itemsPerPage).ceil().clamp(1, 999999);
    _currentPage = _currentPage.clamp(1, _totalPages);
    final start = (_currentPage - 1) * _itemsPerPage;
    final end = (_currentPage * _itemsPerPage).clamp(0, src.length);
    _displayed = src.sublist(start, end);
    setState(() {});
  }

  Future<bool> _checkProxy(ProxyItem p) async {
    setState(() => _checking = p.address);
    final sw = Stopwatch()..start();
    try {
      final client = HttpClient();
      client.findProxy = (_) => 'PROXY ${p.address}';
      client.connectionTimeout = const Duration(seconds: 8);
      final req = await client.getUrl(Uri.parse(_testUrl));
      final resp = await req.close().timeout(const Duration(seconds: 8));
      await resp.drain();
      sw.stop();
      if (resp.statusCode >= 200 && resp.statusCode < 400) {
        p.latency = sw.elapsedMilliseconds.toDouble();
        setState(() => _checking = '');
        return true;
      }
    } catch (_) {}
    setState(() => _checking = '');
    return false;
  }

  Future<void> _checkSingle(ProxyItem p) async {
    final ok = await _checkProxy(p);
    if (ok) {
      if (!_working.any((w) => w.address == p.address)) {
        _working.add(p);
        await _saveWorking();
        widget.notifier.showWorking(p.address, p.latency);
      }
    } else {
      _all.removeWhere((x) => x.address == p.address);
      _apply();
    }
    setState(() {});
  }

  Future<void> _checkAll() async {
    setState(() => _loading = true);
    for (final p in List.from(_displayed)) { await _checkSingle(p); }
    setState(() => _loading = false);
  }

  void _copy(String t) => ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('تم النسخ: $t')));

  void _showTestUrlDialog() {
    final controller = TextEditingController(text: _testUrl);
    showDialog(context: context, builder: (ctx) => AlertDialog(
      title: const Text('الموقع المستهدف للاختبار'),
      content: TextField(controller: controller, decoration: const InputDecoration(hintText: 'https://example.com')),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('إلغاء')),
        FilledButton(onPressed: () { setState(() => _testUrl = controller.text); Navigator.pop(ctx); }, child: const Text('حفظ')),
      ],
    ));
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: ThemeData(useMaterial3: true, colorSchemeSeed: Colors.teal, brightness: Brightness.dark),
      home: Scaffold(
        appBar: AppBar(
          title: const Text('ملك البروكسي 👑'),
          actions: [
            IconButton(icon: const Icon(Icons.link), onPressed: _showTestUrlDialog, tooltip: 'تغيير الموقع'),
            IconButton(icon: const Icon(Icons.refresh), onPressed: _fetch),
          ],
        ),
        drawer: Drawer(child: ListView(children: [
          DrawerHeader(decoration: BoxDecoration(color: Theme.of(context).colorScheme.primaryContainer), child: const Center(child: Text('القوائم', style: TextStyle(fontSize: 22)))),
          ListTile(leading: const Icon(Icons.public), title: const Text('كل البروكسيات'), selected: _filter == 'all', onTap: () { setState(() => { _filter = 'all'; _currentPage = 1; }); _apply(); Navigator.pop(context); }),
          ListTile(leading: const Text('🇪🇬', style: TextStyle(fontSize: 22)), title: const Text('بروكسيات مصرية فقط'), selected: _filter == 'eg', onTap: () { setState(() => { _filter = 'eg'; _currentPage = 1; }); _apply(); Navigator.pop(context); }),
          ListTile(leading: const Text('🌍', style: TextStyle(fontSize: 22)), title: const Text('بروكسيات عربية'), selected: _filter == 'arab', onTap: () { setState(() => { _filter = 'arab'; _currentPage = 1; }); _apply(); Navigator.pop(context); }),
          const Divider(),
          ListTile(leading: const Icon(Icons.check_circle, color: Colors.green), title: Text('الشغالة (${_working.length})'), onTap: () {
            Navigator.pop(context);
            Navigator.push(context, MaterialPageRoute(builder: (_) => WorkingPage(working: _working, onCopy: _copy, onTest: _checkProxy, notifier: widget.notifier)));
          }),
        ])),
        body: Column(children: [
          if (_loading) const LinearProgressIndicator(),
          Padding(padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4), child: Row(children: [
            Text('${_all.length} بروكسي', style: const TextStyle(fontSize: 14)),
            const SizedBox(width: 8),
            Text('صفحة $_currentPage/$_totalPages', style: const TextStyle(fontSize: 14, color: Colors.grey)),
            const Spacer(),
            FilledButton.icon(onPressed: _loading ? null : _checkAll, icon: const Icon(Icons.play_arrow, size: 18), label: const Text('فحص الكل')),
          ])),
          Expanded(child: ListView.builder(itemCount: _displayed.length, itemBuilder: (_, i) {
            final p = _displayed[i];
            final busy = _checking == p.address;
            return Card(margin: const EdgeInsets.symmetric(horizontal: 8, vertical: 2), child: ListTile(
              leading: Text(p.flag, style: const TextStyle(fontSize: 24)),
              title: Text('${p.country} • ${p.address}', style: const TextStyle(fontSize: 14)),
              subtitle: Text('${p.protocol.toUpperCase()} ${p.latency > 0 ? "• ${p.latency.toStringAsFixed(0)}ms" : ""}'),
              trailing: busy ? const SizedBox(width: 20, height: 20, child: CircularProgressIndicator(strokeWidth: 2)) : IconButton(icon: const Icon(Icons.network_check), onPressed: () => _checkSingle(p)),
              onTap: () => _copy(p.address),
            ));
          })),
          Container(padding: const EdgeInsets.symmetric(vertical: 8), child: Row(mainAxisAlignment: MainAxisAlignment.center, children: [
            IconButton(icon: const Icon(Icons.chevron_left), onPressed: _currentPage > 1 ? () { setState(() => _currentPage--); _apply(); } : null),
            Text('$_currentPage / $_totalPages'),
            IconButton(icon: const Icon(Icons.chevron_right), onPressed: _currentPage < _totalPages ? () { setState(() => _currentPage++); _apply(); } : null),
            const SizedBox(width: 16),
            ElevatedButton(onPressed: _showPageDialog, child: const Text('تغيير الصفحة')),
          ])),
        ]),
      ),
    );
  }

  void _showPageDialog() {
    final controller = TextEditingController(text: '$_currentPage');
    showDialog(context: context, builder: (ctx) => AlertDialog(
      title: const Text('انتقل إلى صفحة'),
      content: TextField(controller: controller, keyboardType: TextInputType.number),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('إلغاء')),
        FilledButton(onPressed: () { final v = int.tryParse(controller.text); if (v != null && v >= 1 && v <= _totalPages) { setState(() => _currentPage = v); _apply(); } Navigator.pop(ctx); }, child: const Text('انتقال')),
      ],
    ));
  }
}

class WorkingPage extends StatelessWidget {
  final List<ProxyItem> working;
  final void Function(String) onCopy;
  final Future<bool> Function(ProxyItem) onTest;
  final ProxyNotifier notifier;
  const WorkingPage({super.key, required this.working, required this.onCopy, required this.onTest, required this.notifier});
  @override
  Widget build(BuildContext context) {
    return Scaffold(appBar: AppBar(title: Text('الشغالة (${working.length})')), body: ListView.builder(itemCount: working.length, itemBuilder: (_, i) {
      final p = working[i];
      return Card(margin: const EdgeInsets.symmetric(horizontal: 8, vertical: 2), child: ListTile(
        leading: Text(p.flag, style: const TextStyle(fontSize: 24)),
        title: Text('${p.country} • ${p.address}'),
        subtitle: Text('${p.latency.toStringAsFixed(0)}ms'),
        trailing: IconButton(icon: const Icon(Icons.refresh), onPressed: () async { final ok = await onTest(p); if (context.mounted) { ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(ok ? 'شغال ✅ ${p.latency.toStringAsFixed(0)}ms' : 'غير شغال ❌'))); } }),
        onTap: () => onCopy(p.address),
      ));
    }));
  }
}
