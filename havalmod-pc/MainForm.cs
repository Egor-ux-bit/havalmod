using System.Drawing;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Windows.Forms;
using M6ModPc.Adb;

namespace M6ModPc;

public sealed class MainForm : Form
{
    private const string DefaultServer = "http://89.125.237.63:8008";

    private static readonly Color ColBg = Color.FromArgb(13, 16, 20);
    private static readonly Color ColPanel = Color.FromArgb(20, 26, 34);
    private static readonly Color ColCard = Color.FromArgb(26, 34, 45);
    private static readonly Color ColText = Color.FromArgb(233, 238, 245);
    private static readonly Color ColMuted = Color.FromArgb(139, 151, 168);
    private static readonly Color ColAccent = Color.FromArgb(255, 106, 26);
    private static readonly Color ColAccent2 = Color.FromArgb(255, 176, 46);

    private readonly AdbClient _adb = new();
    private readonly System.Windows.Forms.Timer _mirrorTimer = new() { Interval = 800 };
    private readonly HttpClient _http = new() { Timeout = TimeSpan.FromSeconds(15) };

    private TextBox _hostBox;
    private TextBox _portBox;
    private Button _connectBtn;
    private Label _topStatus;
    private PictureBox _screenBox;
    private Label _mirrorStatus;
    private TextBox _textBox;
    private TextBox _serverBox;
    private TextBox _serialBox;
    private TextBox _codeBox;
    private TextBox _actResult;
    private ToolStripStatusLabel _statusLabel;

    private bool _busy;
    private Point _downPoint;
    private bool _pressed;

    public MainForm()
    {
        Text = "🚗 M6 Mod — ПК пульт для головного устройства Haval";
        Width = 1240;
        Height = 860;
        MinimumSize = new Size(980, 680);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = ColBg;
        ForeColor = ColText;
        Font = new Font("Segoe UI", 9.5f);
        BuildUi();
        _mirrorTimer.Tick += async (_, _) => await MirrorTickAsync();
        _mirrorTimer.Start();
    }

    private void BuildUi()
    {
        var header = new Panel
        {
            Dock = DockStyle.Top,
            Height = 64,
            BackColor = ColPanel,
            Padding = new Padding(16, 8, 16, 8)
        };
        var brand = new Label
        {
            Dock = DockStyle.Left,
            AutoSize = true,
            Text = "🚗 M6 Mod",
            Font = new Font("Segoe UI", 16f, FontStyle.Bold),
            ForeColor = ColAccent,
            TextAlign = ContentAlignment.MiddleLeft,
            Padding = new Padding(0, 6, 0, 0)
        };
        var subtitle = new Label
        {
            Dock = DockStyle.Fill,
            AutoSize = false,
            Text = "  Пульт головного устройства Haval M6 — экран, клавиатура, активация",
            ForeColor = ColMuted,
            TextAlign = ContentAlignment.MiddleLeft,
            Padding = new Padding(10, 8, 0, 0)
        };
        header.Controls.Add(subtitle);
        header.Controls.Add(brand);

        var top = new FlowLayoutPanel
        {
            Dock = DockStyle.Top,
            Height = 46,
            WrapContents = false,
            BackColor = ColBg,
            Padding = new Padding(12, 4, 12, 4)
        };

        _hostBox = MakeTextBox(170);
        _hostBox.Text = "192.168.1.50";
        _portBox = MakeTextBox(70);
        _portBox.Text = "5555";
        _connectBtn = MakeButton("🔌 Подключить");
        _connectBtn.Click += Connect_Click;
        _topStatus = new Label
        {
            AutoSize = true,
            ForeColor = ColMuted,
            Margin = new Padding(12, 8, 0, 0),
            Text = "🔴 Не подключено"
        };

        top.Controls.Add(MakeInlineLabel("🌐 IP ГУ:"));
        top.Controls.Add(_hostBox);
        top.Controls.Add(MakeInlineLabel("Порт:"));
        top.Controls.Add(_portBox);
        top.Controls.Add(_connectBtn);
        top.Controls.Add(_topStatus);

        var tabs = new TabControl { Dock = DockStyle.Fill };
        tabs.TabPages.Add(BuildScreenTab());
        tabs.TabPages.Add(BuildKeyboardTab());
        tabs.TabPages.Add(BuildActivationTab());

        var strip = new StatusStrip { BackColor = ColPanel };
        _statusLabel = new ToolStripStatusLabel("🚀 Готов") { ForeColor = ColText };
        strip.Items.Add(_statusLabel);

        Controls.Add(strip);
        Controls.Add(tabs);
        Controls.Add(top);
        Controls.Add(header);
    }

    private TabPage BuildScreenTab()
    {
        var page = new TabPage("🖥  Экран ГУ") { BackColor = ColBg };
        var layout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 1,
            RowCount = 3,
            Padding = new Padding(10)
        };
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 28));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 26));

        var hint = new Label
        {
            Dock = DockStyle.Fill,
            ForeColor = ColMuted,
            TextAlign = ContentAlignment.MiddleLeft,
            Text = "👆 Клик — касание · ✋ протяжка — свайп · ⌨️ клавиатура работает, когда фокус на экране (клик по картинке)"
        };

        var frame = new FramePanel
        {
            Dock = DockStyle.Fill,
            BackColor = ColBg
        };

        _screenBox = new PictureBox
        {
            Dock = DockStyle.Fill,
            BackColor = Color.Black,
            SizeMode = PictureBoxSizeMode.Zoom,
            TabStop = true,
            TabIndex = 0
        };
        _screenBox.MouseDown += ScreenBox_MouseDown;
        _screenBox.MouseUp += ScreenBox_MouseUp;
        _screenBox.KeyDown += ScreenBox_KeyDown;
        _screenBox.KeyPress += ScreenBox_KeyPress;
        _screenBox.Resize += ScreenBox_Resize;
        frame.Controls.Add(_screenBox);

        _mirrorStatus = new Label
        {
            Dock = DockStyle.Fill,
            ForeColor = ColMuted,
            TextAlign = ContentAlignment.MiddleLeft,
            Text = "🔄 Нет сигнала — нажмите «🔌 Подключить»"
        };

        layout.Controls.Add(hint, 0, 0);
        layout.Controls.Add(frame, 0, 1);
        layout.Controls.Add(_mirrorStatus, 0, 2);
        page.Controls.Add(layout);
        return page;
    }

    private TabPage BuildKeyboardTab()
    {
        var page = new TabPage("🕹  Пульт") { BackColor = ColBg };
        var layout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 1,
            RowCount = 3,
            Padding = new Padding(12)
        };
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 44));
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 96));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        var inputRow = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 1 };
        inputRow.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        inputRow.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));

        _textBox = MakeTextBox(300);
        _textBox.Dock = DockStyle.Fill;
        _textBox.Margin = new Padding(0, 6, 8, 6);
        _textBox.PlaceholderText = "✏️ Текст для ввода на ГУ (латиница)";
        var sendBtn = MakeButton("📨 Ввести на ГУ");
        sendBtn.Dock = DockStyle.Fill;
        sendBtn.Click += (_, _) => SendTextFromBox();
        inputRow.Controls.Add(_textBox, 0, 0);
        inputRow.Controls.Add(sendBtn, 1, 0);

        var keysFlow = new FlowLayoutPanel { Dock = DockStyle.Fill, WrapContents = true };
        AddKeyButton(keysFlow, "⏎ Enter", 66);
        AddKeyButton(keysFlow, "⌫ Backspace", 67);
        AddKeyButton(keysFlow, "⬅ Назад", 4);
        AddKeyButton(keysFlow, "🏠 Домой", 3);
        AddKeyButton(keysFlow, "☰ Меню", 187);
        AddKeyButton(keysFlow, "🔉 Тише", 25);
        AddKeyButton(keysFlow, "🔊 Громче", 24);
        AddKeyButton(keysFlow, "⏯ Play/Pause", 85);

        var hint = new Label
        {
            Dock = DockStyle.Fill,
            ForeColor = ColMuted,
            Text = "⌨️ Физическая клавиатура: откройте вкладку «🖥 Экран ГУ», кликните по картинке и печатайте — буквы, цифры, Enter, Backspace, стрелки, Esc (назад).\r\n💬 Текст через ADB вводится только латиницей, цифрами и знаками препинания."
        };

        layout.Controls.Add(inputRow, 0, 0);
        layout.Controls.Add(keysFlow, 0, 1);
        layout.Controls.Add(hint, 0, 2);
        page.Controls.Add(layout);
        return page;
    }

    private TabPage BuildActivationTab()
    {
        var page = new TabPage("🔑  Активация") { BackColor = ColBg };
        var layout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 2,
            RowCount = 7,
            Padding = new Padding(12)
        };
        layout.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 180));
        layout.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        for (int i = 0; i < 4; i++) layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 38));
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 44));
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 26));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        _serverBox = MakeTextBox(320);
        _serverBox.Text = DefaultServer;
        _serialBox = MakeTextBox(200);
        _codeBox = MakeTextBox(200);
        _actResult = new TextBox
        {
            Multiline = true,
            ReadOnly = true,
            ScrollBars = ScrollBars.Vertical,
            Dock = DockStyle.Fill,
            BackColor = ColCard,
            ForeColor = ColText,
            BorderStyle = BorderStyle.FixedSingle
        };

        var actionRow = new FlowLayoutPanel { Dock = DockStyle.Fill, WrapContents = false };
        var activateBtn = MakeButton("✅ Проверить код");
        activateBtn.Click += Activate_Click;
        var adminBtn = MakeButton("🛠 Открыть админ-панель");
        adminBtn.BackColor = ColCard;
        adminBtn.ForeColor = ColText;
        adminBtn.Click += OpenAdmin_Click;
        actionRow.Controls.Add(activateBtn);
        actionRow.Controls.Add(adminBtn);

        layout.Controls.Add(MakeGridLabel("🌐 Адрес сервера:"), 0, 0);
        layout.Controls.Add(_serverBox, 1, 0);
        layout.Controls.Add(MakeGridLabel("📱 Серийный номер ГУ:"), 0, 1);
        layout.Controls.Add(_serialBox, 1, 1);
        layout.Controls.Add(MakeGridLabel("🔑 Код активации:"), 0, 2);
        layout.Controls.Add(_codeBox, 1, 2);
        layout.Controls.Add(actionRow, 1, 3);
        layout.Controls.Add(MakeGridLabel("📋 Результат:"), 0, 4);
        layout.Controls.Add(_actResult, 1, 6);

        page.Controls.Add(layout);
        return page;
    }

    private Label MakeInlineLabel(string text) => new()
    {
        Text = text,
        AutoSize = true,
        ForeColor = ColText,
        Margin = new Padding(6, 8, 4, 0)
    };

    private Label MakeGridLabel(string text) => new()
    {
        Text = text,
        Dock = DockStyle.Fill,
        ForeColor = ColText,
        TextAlign = ContentAlignment.MiddleLeft
    };

    private TextBox MakeTextBox(int width) => new()
    {
        Width = width,
        BackColor = ColCard,
        ForeColor = ColText,
        BorderStyle = BorderStyle.FixedSingle,
        Margin = new Padding(4, 6, 4, 6)
    };

    private Button MakeButton(string text) => new()
    {
        Text = text,
        AutoSize = true,
        FlatStyle = FlatStyle.Flat,
        BackColor = ColAccent,
        ForeColor = Color.FromArgb(20, 16, 10),
        Padding = new Padding(10, 4, 10, 4),
        Margin = new Padding(4),
        UseVisualStyleBackColor = false
    };

    private void AddKeyButton(FlowLayoutPanel parent, string caption, int keyCode)
    {
        var btn = MakeButton(caption);
        btn.Click += (_, _) => SendKey(keyCode);
        parent.Controls.Add(btn);
    }

    private void ScreenBox_Resize(object sender, EventArgs e)
    {
        if (_screenBox.Width <= 0 || _screenBox.Height <= 0) return;
        using var path = FramePanel.Rounded(new Rectangle(0, 0, _screenBox.Width, _screenBox.Height), 12);
        var old = _screenBox.Region;
        _screenBox.Region = new Region(path);
        old?.Dispose();
    }

    private async Task MirrorTickAsync()
    {
        if (_busy || !_adb.IsConnected || IsDisposed) return;
        _busy = true;
        try
        {
            var bytes = await Task.Run(() => _adb.Screencap());
            if (IsDisposed) return;
            Bitmap bmp;
            using (var ms = new MemoryStream(bytes))
            using (var tmp = new Bitmap(ms))
            {
                bmp = new Bitmap(tmp);
            }
            var old = _screenBox.Image;
            _screenBox.Image = bmp;
            old?.Dispose();
            _mirrorStatus.Text = $"🟢 Экран ГУ {bmp.Width}×{bmp.Height} · 🔄 обновление ~1 кадр/с";
        }
        catch (Exception ex)
        {
            if (!IsDisposed) _mirrorStatus.Text = "⚠️ Ошибка: " + ex.Message;
        }
        finally
        {
            _busy = false;
        }
    }

    private async void Connect_Click(object sender, EventArgs e)
    {
        var host = _hostBox.Text.Trim();
        if (host.Length == 0)
        {
            _topStatus.Text = "⚠️ Укажите IP головного устройства";
            return;
        }
        if (!int.TryParse(_portBox.Text.Trim(), out var port) || port <= 0 || port > 65535) port = 5555;
        _adb.Host = host;
        _adb.Port = port;
        _connectBtn.Enabled = false;
        _topStatus.Text = "🟡 Подключение…";
        try
        {
            var size = await Task.Run(() =>
            {
                _adb.Connect();
                return _adb.ScreenSize();
            });
            _topStatus.Text = size != null
                ? $"🟢 Подключено {host}:{port} · экран {size.Value.w}×{size.Value.h}"
                : $"🟢 Подключено {host}:{port}";
            _statusLabel.Text = _topStatus.Text;
        }
        catch (Exception ex)
        {
            _topStatus.Text = "🔴 Ошибка: " + ex.Message;
        }
        finally
        {
            _connectBtn.Enabled = true;
        }
    }

    private void ScreenBox_MouseDown(object sender, MouseEventArgs e)
    {
        if (e.Button != MouseButtons.Left) return;
        _pressed = true;
        _downPoint = e.Location;
        _screenBox.Focus();
    }

    private void ScreenBox_MouseUp(object sender, MouseEventArgs e)
    {
        if (!_pressed || e.Button != MouseButtons.Left) return;
        _pressed = false;
        if (_screenBox.Image == null || !_adb.IsConnected) return;
        var start = MapToScreen(_downPoint);
        var end = MapToScreen(e.Location);
        var dist = Math.Sqrt(Math.Pow(end.x - start.x, 2) + Math.Pow(end.y - start.y, 2));
        int sx = start.x, sy = start.y, ex = end.x, ey = end.y;
        Task.Run(() =>
        {
            try
            {
                if (dist < 20) _adb.Tap(sx, sy);
                else _adb.Swipe(sx, sy, ex, ey, 300);
            }
            catch (Exception err)
            {
                SafeStatus("⚠️ Ошибка: " + err.Message);
            }
        });
    }

    private (int x, int y) MapToScreen(Point p)
    {
        var img = _screenBox.Image;
        if (img == null) return (0, 0);
        float vw = _screenBox.ClientSize.Width;
        float vh = _screenBox.ClientSize.Height;
        float iw = img.Width;
        float ih = img.Height;
        float scale = Math.Min(vw / iw, vh / ih);
        float dw = iw * scale;
        float dh = ih * scale;
        float left = (vw - dw) / 2f;
        float top = (vh - dh) / 2f;
        int sx = (int)((p.X - left) / scale);
        int sy = (int)((p.Y - top) / scale);
        return (Math.Clamp(sx, 0, img.Width - 1), Math.Clamp(sy, 0, img.Height - 1));
    }

    private void ScreenBox_KeyDown(object sender, KeyEventArgs e)
    {
        int? code = e.KeyCode switch
        {
            Keys.Enter => 66,
            Keys.Back => 67,
            Keys.Escape => 4,
            Keys.Up => 19,
            Keys.Down => 20,
            Keys.Left => 21,
            Keys.Right => 22,
            Keys.Delete => 112,
            _ => null
        };
        if (code == null) return;
        e.Handled = true;
        e.SuppressKeyPress = true;
        SendKey(code.Value);
    }

    private void ScreenBox_KeyPress(object sender, KeyPressEventArgs e)
    {
        var c = e.KeyChar;
        if (char.IsControl(c)) return;
        e.Handled = true;
        if (!_adb.IsConnected) return;
        var ch = c.ToString();
        Task.Run(() =>
        {
            try { _adb.Text(ch); }
            catch (Exception err) { SafeStatus("⚠️ Ошибка: " + err.Message); }
        });
    }

    private void SendKey(int code)
    {
        if (!_adb.IsConnected) return;
        Task.Run(() =>
        {
            try { _adb.Key(code); }
            catch (Exception err) { SafeStatus("⚠️ Ошибка: " + err.Message); }
        });
    }

    private void SendTextFromBox()
    {
        var text = _textBox.Text;
        if (text.Length == 0 || !_adb.IsConnected) return;
        _textBox.Clear();
        Task.Run(() =>
        {
            try { _adb.Text(text); }
            catch (Exception err) { SafeStatus("⚠️ Ошибка: " + err.Message); }
        });
    }

    private void SafeStatus(string text)
    {
        if (IsDisposed) return;
        try
        {
            BeginInvoke(new Action(() =>
            {
                if (!IsDisposed) _statusLabel.Text = text;
            }));
        }
        catch
        {
        }
    }

    private void OpenAdmin_Click(object sender, EventArgs e)
    {
        var baseUrl = _serverBox.Text.Trim().TrimEnd('/');
        if (baseUrl.Length == 0) baseUrl = DefaultServer;
        try
        {
            System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(baseUrl + "/admin")
            {
                UseShellExecute = true
            });
        }
        catch (Exception ex)
        {
            _actResult.Text = "⚠️ Не удалось открыть браузер: " + ex.Message;
        }
    }

    private async void Activate_Click(object sender, EventArgs e)
    {
        var baseUrl = _serverBox.Text.Trim().TrimEnd('/');
        var serial = _serialBox.Text.Trim();
        var code = _codeBox.Text.Trim().ToUpperInvariant();
        if (baseUrl.Length == 0 || serial.Length == 0 || code.Length == 0)
        {
            _actResult.Text = "⚠️ Заполните адрес сервера, серийный номер и код.";
            return;
        }
        _actResult.Text = "⏳ Проверка кода…";
        try
        {
            var payload = JsonSerializer.Serialize(new { serial, kind = "firmware", code });
            using var content = new StringContent(payload, Encoding.UTF8, "application/json");
            using var resp = await _http.PostAsync(baseUrl + "/api/v1/activate", content);
            var body = await resp.Content.ReadAsStringAsync();
            if (resp.IsSuccessStatusCode)
            {
                try
                {
                    using var doc = JsonDocument.Parse(body);
                    var features = "";
                    if (doc.RootElement.TryGetProperty("features", out var f) && f.ValueKind == JsonValueKind.Array)
                    {
                        features = string.Join(", ", f.EnumerateArray().Select(x => x.GetString()));
                    }
                    _actResult.Text = "✅ Код принят." + (features.Length > 0 ? "\r\n🎛 Функции: " + features : "");
                }
                catch
                {
                    _actResult.Text = "✅ Код принят: " + body;
                }
            }
            else
            {
                _actResult.Text = $"❌ Код не принят (HTTP {(int)resp.StatusCode}): {body}";
            }
        }
        catch (Exception ex)
        {
            _actResult.Text = "⚠️ Ошибка сети: " + ex.Message;
        }
    }

    protected override void OnFormClosed(FormClosedEventArgs e)
    {
        _mirrorTimer.Stop();
        _adb.Dispose();
        _http.Dispose();
        base.OnFormClosed(e);
    }
}
