package com.copecute.keyboard.dict;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.inputmethodservice.InputMethodService;
import android.view.ContextThemeWrapper;
import android.widget.ArrayAdapter;
import java.util.ArrayList;
import java.util.List;
import com.copecute.keyboard.*;

public final class DictionarySwitcher
{
  Context _ctx;
  InputMethodService _ims;
  Dictionaries _dicts;
  SupportedDictionaries _sd;
  Callback _callback;

  public DictionarySwitcher(InputMethodService ims, Dictionaries dicts,
      Callback callback)
  {
    this((Context)ims, ims, dicts, callback);
  }

  public DictionarySwitcher(Context ctx, Dictionaries dicts, Callback callback)
  {
    this(ctx, null, dicts, callback);
  }

  private DictionarySwitcher(Context ctx, InputMethodService ims,
      Dictionaries dicts, Callback callback)
  {
    _ctx = ctx;
    _ims = ims;
    _dicts = dicts;
    _sd = SupportedDictionaries.get(ctx.getResources());
    _callback = callback;
  }

  public void choose()
  {
    final List<String> dict_names = new ArrayList<String>(_dicts.get_installed());
    List<String> labels = new ArrayList<String>();
    for (String name : dict_names)
      labels.add(_sd.get_display_name(name));
    Context themedCtx = new ContextThemeWrapper(_ctx, R.style.appTheme);
    ArrayAdapter adapter =
      new ArrayAdapter(themedCtx, android.R.layout.simple_list_item_1, labels);
    AlertDialog dialog = new AlertDialog.Builder(themedCtx)
      .setTitle(R.string.dictionary_switcher_title)
      .setAdapter(adapter, new DialogInterface.OnClickListener(){
        public void onClick(DialogInterface _d, int which)
        {
          _callback.on_change_dictionary(dict_names.get(which));
        }
      })
      .setPositiveButton(R.string.launcher_button_dictionaries,
        new DialogInterface.OnClickListener(){
          public void onClick(DialogInterface _d, int _which)
          {
            _callback.launch_dictionaries_activity();
          }
        })
      .setNegativeButton(android.R.string.cancel, null)
      .create();
    if (_ims != null)
      Utils.show_dialog_on_ime(dialog, _ims);
    else
      dialog.show();
  }

  public interface Callback
  {
    /** Called when the user switches dictionary. */
    public void on_change_dictionary(String dict_name);
    /** Open the dictionaries activity */
    public void launch_dictionaries_activity();
  }
}
