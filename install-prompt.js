(() => {
  const panel = document.getElementById('agent-install');
  const games = {
    buk: {
      title: 'Буквоград', version: '1.1.0', code: 17, sdk: 26,
      apk: 'https://raw.githubusercontent.com/azamat-n/bukvograd/718fbcb3ebd40745675d3794574d507ded906be8/releases/Bukvograd-1.1.0.apk',
      sha: 'd0f33fae898b6cd1ec2edad1eabac300aad0d3cd4831396b35f0cc5c72bae552',
      component: 'ru.bukvograd.game/ru.bukvograd.MainActivity',
      note: 'Полная версия. Ставится отдельно от ru.bukvograd.demo, прогресс демоверсии не переносится.'
    },
    quiz: {
      title: 'Квиз для друзей', version: '1.5.1', code: 10, sdk: 24,
      apk: 'https://github.com/azamat-n/quiz-friends-tv/releases/download/v1.5.1/Quiz-Friends-TV.apk',
      sha: 'a8ac16797645c126ab95ee0636f6765c077aab1989efe9726db00810b996fbc1',
      component: 'com.example.tvquiz.friends/com.example.tvquiz.MainActivity',
      note: 'Отладочная сборка для домашней сети. Оставь игру в лобби с QR-кодом, партию не начинай.'
    }
  };
  const main = games[panel.dataset.game];
  const both = panel.querySelector('input');
  const preview = panel.querySelector('details');
  const field = panel.querySelector('textarea');
  const status = panel.querySelector('[role=status]');
  const copy = panel.querySelector('button');

  function describe(g) {
    return `«${g.title}» ${g.version}, versionCode ${g.code}, минимум API ${g.sdk}.
${g.note}
APK: ${g.apk}
SHA-256: ${g.sha}
Компонент: ${g.component}`;
  }
  function update() {
    const selected = both.checked ? Object.values(games).filter(g => g !== main).concat(main) : [main];
    panel.querySelector('.both-note').hidden = !both.checked;
    status.textContent = '';
    field.value = `Установи и запусти на моём Android TV или Google TV ${selected.map(g=>'«'+g.title+'»').join(' и ')}. Выполни работу сам в пределах доступных прав. Общайся со мной по-русски.

1. Проверь возможности. Есть ли у тебя терминал на моём компьютере и доступ к его домашней сети? Определи ОС, проверь adb version и adb devices -l. Наличие терминала в облаке не означает доступ к телевизору. Если ты обычный чат или работаешь в изолированной среде без локального подключения, честно скажи об этом. Объясни, как открыть локального агента с терминалом на компьютере, подключить компьютер и ТВ к одному домашнему роутеру без гостевой изоляции и вставить туда этот текст. Если агента нет, предложи пошаговую установку с флешки. Не выдавай инструкции за выполненные действия.

2. Если ADB отсутствует, найди его в Android SDK или используй официальные Platform Tools для моей ОС с https://developer.android.com/tools/releases/platform-tools в отдельной временной папке. Проверь adb devices -l и adb mdns services. Используй только мои локальные устройства и адреса, показанные самим ТВ. Не сканируй подсеть и не открывай порты в интернет.

Если обнаружено несколько разных телевизоров для подключения, сначала предложи выбрать один по модели и адресу.

3. Если подключения нет, помоги мне по шагам. Для беспроводной отладки попроси меня подключить оба устройства к одной доверенной Wi-Fi сети. На ТВ открой «Настройки» → «Система» или «Об устройстве» → «Сборка Android TV», нажми OK 7 раз, затем вернись в «Для разработчиков». Названия зависят от модели. На Android TV 13+ при наличии «Беспроводной отладки» попроси меня включить её и открыть сопряжение по коду. Выполни adb pair IP:ПОРТ_СОПРЯЖЕНИЯ, дай мне ввести одноразовый код в локальном терминале. Не проси отправлять код в чат. Затем, если нужно, adb connect IP:ПОРТ_ПОДКЛЮЧЕНИЯ с главного экрана отладки. Порты могут различаться. На старых моделях используй доступную сетевую отладку по адресу и порту, указанным на ТВ. Если модель её не поддерживает, предложи флешку. При unauthorized попроси подтвердить на моём телевизоре запрос именно этого компьютера. Не обходи защиту. Повторно проверь подключение.

4. Сверь модель, версию Android и признаки ТВ (ro.build.characteristics, android.software.leanback или android.hardware.type.television). Исключи телефоны, эмуляторы, дубли и offline. Если доступно несколько ТВ или приставок, покажи нумерованный список с моделями и локальными адресами и дождись моего выбора до установки. При сомнении уточни устройство. При одном однозначно подходящем ТВ продолжай. Все команды для устройства выполняй через adb -s SERIAL, подставляя выбранный идентификатор.

5. Используй только перечисленные ниже APK. Скачай по HTTPS во временную папку, проверь SHA-256 каждого файла до установки. При несовпадении не устанавливай его. Проверь ro.build.version.sdk и уже установленную версию через adb -s SERIAL shell dumpsys package PACKAGE. PACKAGE — часть компонента до косой черты. Устанавливай совместимые APK командой adb -s SERIAL install -r ПУТЬ_К_APK. Ту же или более новую установленную версию оставь на месте. Не удаляй приложения, не стирай данные, не понижай версии. При конфликте подписей остановись для этой игры и объясни причину.

${selected.map(describe).join('\n\n')}

6. Проверь фактическую версию каждого приложения. Запусти каждую успешно установленную или уже имеющуюся игру по порядку через adb -s SERIAL shell am start -W -n КОМПОНЕНТ. После каждого запуска проверь активное окно через dumpsys activity activities или dumpsys window. Оставь на экране «${main.title}». Сообщи модель ТВ, что установлено, что запущено и что не получилось. Не утверждай, что видел экран, если проверил только журнал. Отключи только созданное тобой сетевое соединение adb disconnect IP:ПОРТ и напомни мне выключить временно включённую отладку.`;
  }
  both.addEventListener('change', update);
  copy.addEventListener('click', async () => {
    const value = field.value;
    try {
      await navigator.clipboard.writeText(value);
      if (value === field.value) status.textContent = 'Скопировано. Вставьте текст в чат агента на компьютере.';
    } catch {
      preview.open = true;
      field.focus();
      field.select();
      status.textContent = 'Текст выделен. Выберите «Копировать» в меню устройства.';
    }
  });
  update();
  panel.hidden = false;
})();
