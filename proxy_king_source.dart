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
      final a = _plugin.resolvePlatformSpecificImplementation<
          AndroidFlutterLocalNotificationsPlugin>();
      await a?.requestNotificationsPermission();
    } catch (_) {}
  }
  Future<void> showWorking(String proxy, double ms) async {
    const android = AndroidNotificationDetails('proxy_working', 'بروكسي شغال',
        importance: Importance.high, priority: Priority.high);
    await _plugin.show(proxy.hashCode, '✅ بروكسي شغال',
        '$proxy • ${ms.toStringAsFixed(0)}ms', NotificationDetails(android: android));
  }
  Future<void> showNewProxies(int count) async {
    const android = AndroidNotificationDetails('proxy_new', 'بروكسيات جديدة',
        importance: Importance.defaultImportance, priority: Priority.defaultPriority);
    await _plugin.show(999, '🌐 بروكسيات جديدة',
        'تمت إضافة $count بروكسي جديد', NotificationDetails(android: android));
  }
}

class ProxyItem {
  final String ip, port, protocol, country, countryCode;
  double latency;
  ProxyItem({required this.ip, required this.port, required this.protocol,
    this.country = '', this.countryCode = '', this.latency = 0});
  String get address => '$ip:$port';
  String get flag {
    if (countryCode.length != 2) return '🌐';
    return String.fromCharCodes(
        countryCode.toUpperCase().codeUnits.map((c) => c + 127397));
  }
  Map<String, dynamic> toJson() => {'ip': ip, 'port': port, 'protocol': protocol,
    'country': country, 'countryCode': countryCode, 'latency': latency};
  factory ProxyItem.fromJson(Map<String, dynamic> j) => ProxyItem(
      ip: j['ip'] ?? '', port: j['port'] ?? '', protocol: j['protocol'] ?? 'http',
      country: j['country'] ?? '', countryCode: j['countryCode'] ?? '',
      latency: (j['latency'] ?? 0).toDouble());
}

// 50 مصدر للبروكسيات
const List<String> sources = [
  'https://cdn.jsdelivr.net/gh/ProxyScrape/free-proxy-list@main/proxies/all/data.json',
  'https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/all/data.json',
  'https://raw.githubusercontent.com/stormsia/proxy-list/main/data/proxies.json',
  'https://raw.githubusercontent.com/TheSpeedX/SOCKS-List/master/http.txt',
  'https://raw.githubusercontent.com/TheSpeedX/SOCKS-List/master/socks4.txt',
  'https://raw.githubusercontent.com/TheSpeedX/SOCKS-List/master/socks5.txt',
  'https://raw.githubusercontent.com/Ian-Lusule/Proxies/main/proxies/http.txt',
  'https://raw.githubusercontent.com/Ian-Lusule/Proxies/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/Ian-Lusule/Proxies/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/trio666/proxy-checker/main/http.txt',
  'https://raw.githubusercontent.com/trio666/proxy-checker/main/https.txt',
  'https://raw.githubusercontent.com/trio666/proxy-checker/main/socks4.txt',
  'https://raw.githubusercontent.com/trio666/proxy-checker/main/socks5.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/clarketm/proxy-list/master/proxy-list-raw.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/http.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/https.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/socks4.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/socks5.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/HTTPS_RAW.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/SOCKS4_RAW.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/SOCKS5_RAW.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/http.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/hendrikbgr/Free-Proxy-Repo/master/proxy_list.txt',
  'https://raw.githubusercontent.com/rdavydov/proxy-list/main/proxies/http.txt',
  'https://raw.githubusercontent.com/rdavydov/proxy-list/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/rdavydov/proxy-list/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/yuceltoluyag/GoodProxy/main/raw.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/http.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/https.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/socks4.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/socks5.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/socks4.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/socks5.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/http.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/https.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks4.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks5.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/http.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/socks4.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/socks5.txt',
  'https://raw.githubusercontent.com/sunny9577/proxy-scraper/master/proxies.txt',
  'https://raw.githubusercontent.com/hookzof/socks5_list/master/proxy.txt',
  'https://raw.githubusercontent.com/fyvri/fresh-proxy-list/main/proxies.txt',
  'https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/http.txt',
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
  int _page = 0;
  static const int _pageSize = 1000;
  final TextEditingController _urlController = TextEditingController(text: 'https://httpbin.org/ip');

  @override
  void initState() { super.initState(); _loadSaved(); _fetch(); }

  @override
  void dispose() { _urlController.dispose(); super.dispose(); }

  Future<void> _loadSaved() async {
    final prefs = await SharedPreferences.getInstance();
    _working = (prefs.getStringList('working') ?? [])
        .map((e) => ProxyItem.fromJson(jsonDecode(e))).toList();
    setState(() {});
  }

  Future<void> _save() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setStringList('working', _working.map((p) => jsonEncode(p.toJson())).toList());
  }

  Future<void> _fetch() async {
    setState(() { _loading = true; _page = 0; });
    final oldAddresses = _all.map((e) => e.address).toSet();
    final list = <ProxyItem>[];
    for (final url in sources) {
      try {
        final res = await http.get(Uri.parse(url)).timeout(const Duration(seconds: 15));
        if (res.statusCode == 200) {
          final body = res.body.trim();
          if (body.startsWith('[')) {
            final data = jsonDecode(body);
            if (data is List) {
              for (final e in data) {
                if (e is Map) {
                  final ip = e['ip']?.toString() ?? e['proxy']?.toString() ?? '';
                  final port = e['port']?.toString() ?? '';
                  if (ip.isNotEmpty && port.isNotEmpty) {
                    list.add(ProxyItem(ip: ip, port: port,
                      protocol: e['protocol']?.toString() ?? 'http',
                      country: e['country']?.toString() ?? '',
                      countryCode: e['country_code']?.toString() ?? e['countryCode']?.toString() ?? '',
                      latency: (e['latency_ms'] ?? e['latency'] ?? 0).toDouble()));
                  }
                }
              }
            }
          } else {
            for (final line in body.split('\n')) {
              final t = line.trim();
              if (t.isEmpty) continue;
              final parts = t.split(':');
              if (parts.length >= 2) {
                list.add(ProxyItem(ip: parts[0], port: parts[1], protocol: 'http'));
              }
            }
          }
        }
      } catch (_) {}
    }
    final seen = <String>{};
    _all = list.where((p) => seen.add(p.address)).toList();
    final newOnes = _all.where((p) => !oldAddresses.contains(p.address)).length;
    if (newOnes > 0) widget.notifier.showNewProxies(newOnes);
    _apply();
    setState(() => _loading = false);
  }

  void _apply() {
    var src = _all;
    if (_filter == 'eg') src = src.where((p) => p.countryCode.toUpperCase() == 'EG').toList();
    else if (_filter == 'arab') {
      const arab = {'EG','SA','AE','KW','QA','BH','OM','JO','LB','IQ','SY','YE','SD','LY','TN','DZ','MA','MR','SO','DJ','KM','PS'};
      src = src.where((p) => arab.contains(p.countryCode.toUpperCase())).toList();
    }
    _displayed = src;
    _page = 0;
    setState(() {});
  }

  Future<bool> _checkProxy(ProxyItem p) async {
    setState(() => _checking = p.address);
    final sw = Stopwatch()..start();
    try {
      final client = HttpClient();
      client.findProxy = (_) => 'PROXY ${p.address}';
      client.connectionTimeout = const Duration(seconds: 8);
      final req = await client.getUrl(Uri.parse(_urlController.text));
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
        await _save();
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

  void _showProxyOptions(ProxyItem p) {
    showModalBottomSheet(context: context, builder: (_) => SafeArea(
      child: Column(mainAxisSize: MainAxisSize.min, children: [
        ListTile(leading: const Icon(Icons.copy), title: const Text('نسخ البروكسي'),
          onTap: () { Navigator.pop(context); _copy(p.address); }),
        ListTile(leading: const Icon(Icons.network_check), title: const Text('فحص البروكسي'),
          onTap: () { Navigator.pop(context); _checkSingle(p); }),
        ListTile(leading: const Icon(Icons.link), title: const Text('تعديل رابط الاختبار'),
          onTap: () { Navigator.pop(context); _editTestUrl(); }),
      ]),
    ));
  }

  void _editTestUrl() async {
    final newUrl = await showDialog<String>(context: context, builder: (_) => AlertDialog(
      title: const Text('رابط الاختبار'),
      content: TextField(controller: _urlController, decoration: const InputDecoration(hintText: 'https://example.com')),
      actions: [TextButton(onPressed: () => Navigator.pop(context, _urlController.text), child: const Text('حفظ'))],
    ));
    if (newUrl != null && newUrl.isNotEmpty) setState(() => _urlController.text = newUrl);
  }

  @override
  Widget build(BuildContext context) {
    final totalPages = (_displayed.length / _pageSize).ceil();
    final pageItems = _displayed.skip(_page * _pageSize).take(_pageSize).toList();
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: ThemeData(useMaterial3: true, colorSchemeSeed: Colors.teal, brightness: Brightness.dark),
      home: Scaffold(
        appBar: AppBar(title: const Text('ملك البروكسي 👑'),
          actions: [IconButton(icon: const Icon(Icons.refresh), onPressed: _fetch)]),
        drawer: Drawer(child: ListView(children: [
          DrawerHeader(decoration: BoxDecoration(color: Theme.of(context).colorScheme.primaryContainer),
            child: const Center(child: Text('القوائم', style: TextStyle(fontSize: 22)))),
          ListTile(leading: const Icon(Icons.public), title: const Text('كل البروكسيات'), selected: _filter == 'all',
            onTap: () { setState(() => _filter = 'all'); _apply(); Navigator.pop(context); }),
          ListTile(leading: const Text('🇪🇬', style: TextStyle(fontSize: 22)), title: const Text('بروكسيات مصرية فقط'),
            selected: _filter == 'eg', onTap: () { setState(() => _filter = 'eg'); _apply(); Navigator.pop(context); }),
          ListTile(leading: const Text('🌍', style: TextStyle(fontSize: 22)), title: const Text('بروكسيات عربية'),
            selected: _filter == 'arab', onTap: () { setState(() => _filter = 'arab'); _apply(); Navigator.pop(context); }),
          const Divider(),
          ListTile(leading: const Icon(Icons.check_circle, color: Colors.green), title: Text('الشغالة (${_working.length})'),
            onTap: () { Navigator.pop(context); Navigator.push(context, MaterialPageRoute(
                builder: (_) => WorkingPage(working: _working, onCopy: _copy, onCheck: _checkSingle))); }),
        ])),
        body: Column(children: [
          if (_loading) const LinearProgressIndicator(),
          Padding(padding: const EdgeInsets.all(8), child: Row(children: [
            Text('${_displayed.length} بروكسي', style: const TextStyle(fontSize: 16)),
            const Spacer(),
            FilledButton.icon(onPressed: _loading ? null : _checkAll,
                icon: const Icon(Icons.play_arrow), label: const Text('فحص الكل')),
          ])),
          Expanded(child: ListView.builder(itemCount: pageItems.length, itemBuilder: (_, i) {
            final p = pageItems[i];
            final busy = _checking == p.address;
            return Card(margin: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
              child: ListTile(
                leading: Text(p.flag, style: const TextStyle(fontSize: 28)),
                title: Text('${p.country} • ${p.address}'),
                subtitle: Text('${p.protocol.toUpperCase()} ${p.latency > 0 ? "• ${p.latency.toStringAsFixed(0)}ms" : ""}'),
                trailing: busy ? const SizedBox(width: 20, height: 20, child: CircularProgressIndicator(strokeWidth: 2))
                    : IconButton(icon: const Icon(Icons.network_check), onPressed: () => _checkSingle(p)),
                onTap: () => _showProxyOptions(p),
              ));
          })),
          if (totalPages > 1) Padding(
            padding: const EdgeInsets.all(8),
            child: Row(mainAxisAlignment: MainAxisAlignment.center, children: [
              IconButton(icon: const Icon(Icons.chevron_left), onPressed: _page > 0 ? () => setState(() => _page--) : null),
              Text('صفحة ${_page + 1} من $totalPages'),
              IconButton(icon: const Icon(Icons.chevron_right), onPressed: _page < totalPages - 1 ? () => setState(() => _page++) : null),
            ]),
          ),
        ]),
      ),
    );
  }
}

class WorkingPage extends StatelessWidget {
  final List<ProxyItem> working;
  final void Function(String) onCopy;
  final Future<void> Function(ProxyItem) onCheck;
  const WorkingPage({super.key, required this.working, required this.onCopy, required this.onCheck});
  @override
  Widget build(BuildContext context) {
    return Scaffold(appBar: AppBar(title: Text('الشغالة (${working.length})')),
      body: ListView.builder(itemCount: working.length, itemBuilder: (_, i) {
        final p = working[i];
        return Card(child: ListTile(
          leading: Text(p.flag, style: const TextStyle(fontSize: 28)),
          title: Text('${p.country} • ${p.address}'),
          subtitle: Text('${p.latency.toStringAsFixed(0)}ms'),
          onTap: () => onCopy(p.address),
          trailing: IconButton(icon: const Icon(Icons.refresh), onPressed: () => onCheck(p)),
        ));
      }));
  }
}
