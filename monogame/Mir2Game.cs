using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;

namespace DongYiManHuang;

/// <summary>
/// MonoGame Android host. The renderer uses the original client's 800x600
/// logical coordinate system; real WIL/WIX/MAP assets are loaded by the
/// resource pipeline before any game scene is shown.
/// </summary>
public sealed class Mir2Game : Game
{
    private readonly GraphicsDeviceManager _graphics;
    private SpriteBatch? _spriteBatch;

    public const int LogicalWidth = 800;
    public const int LogicalHeight = 600;

    public Mir2Game()
    {
        _graphics = new GraphicsDeviceManager(this)
        {
            PreferredBackBufferWidth = LogicalWidth,
            PreferredBackBufferHeight = LogicalHeight,
            IsFullScreen = true
        };
        Content.RootDirectory = "Content";
        IsMouseVisible = false;
    }

    protected override void Initialize()
    {
        Window.AllowUserResizing = false;
        base.Initialize();
    }

    protected override void LoadContent()
    {
        _spriteBatch = new SpriteBatch(GraphicsDevice);
        // Intentionally no generated placeholder art. The next milestone
        // binds this renderer to verified local 10th Anniversary resources.
    }

    protected override void Update(GameTime gameTime)
    {
        if (Microsoft.Xna.Framework.Input.GamePad.GetState(PlayerIndex.One).Buttons.Back == Microsoft.Xna.Framework.Input.ButtonState.Pressed)
            Exit();

        base.Update(gameTime);
    }

    protected override void Draw(GameTime gameTime)
    {
        GraphicsDevice.Clear(Color.Black);
        base.Draw(gameTime);
    }
}
