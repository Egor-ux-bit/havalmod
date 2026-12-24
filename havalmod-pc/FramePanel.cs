using System.Drawing;
using System.ComponentModel;
using System.Drawing.Drawing2D;
using System.Windows.Forms;

namespace M6ModPc;

public sealed class FramePanel : Panel
{
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public Color FrameColor { get; set; } = Color.FromArgb(104, 113, 127);
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public Color FrameEdgeColor { get; set; } = Color.FromArgb(158, 168, 182);
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public int CornerRadius { get; set; } = 24;

    public FramePanel()
    {
        DoubleBuffered = true;
        ResizeRedraw = true;
        Padding = new Padding(14);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;

        var outer = new Rectangle(0, 0, Width - 1, Height - 1);
        using (var path = Rounded(outer, CornerRadius))
        using (var brush = new SolidBrush(FrameColor))
        {
            g.FillPath(brush, path);
        }

        var inner = new Rectangle(3, 3, Width - 7, Height - 7);
        using (var pen = new Pen(FrameEdgeColor, 2f))
        using (var path = Rounded(inner, Math.Max(2, CornerRadius - 3)))
        {
            g.DrawPath(pen, path);
        }
    }

    public static GraphicsPath Rounded(Rectangle bounds, int radius)
    {
        var path = new GraphicsPath();
        int d = Math.Max(2, radius * 2);
        if (bounds.Width <= d || bounds.Height <= d)
        {
            path.AddRectangle(bounds);
            return path;
        }
        path.AddArc(bounds.X, bounds.Y, d, d, 180, 90);
        path.AddArc(bounds.Right - d, bounds.Y, d, d, 270, 90);
        path.AddArc(bounds.Right - d, bounds.Bottom - d, d, d, 0, 90);
        path.AddArc(bounds.X, bounds.Bottom - d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }
}
